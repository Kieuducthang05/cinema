package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.booking.Booking;

/**
 * Framework-free orchestration for checkout initiation, idempotent retry, UNKNOWN recovery, and status retrieval.
 * All external HTTP calls to {@link PaymentGateway} happen strictly outside database transactions.
 */
public class PaymentService {

	private final PaymentTransactionPort transactions;
	private final PaymentGateway gateway;

	public PaymentService(PaymentTransactionPort transactions, PaymentGateway gateway) {
		this.transactions = Objects.requireNonNull(transactions, "transactions is required");
		this.gateway = Objects.requireNonNull(gateway, "gateway is required");
	}

	public PaymentSummary initiatePayment(UUID customerId, UUID bookingId, Instant now) {
		return initiatePayment(customerId, bookingId, () -> now);
	}

	public PaymentSummary initiatePayment(UUID customerId, UUID bookingId, Supplier<Instant> nowSupplier) {
		PrepareAttemptResult prepared = transactions.prepareAttempt(customerId, bookingId, gateway.providerCode(), nowSupplier.get());
		PaymentAttempt attempt = prepared.attempt();
		Booking booking = prepared.booking();

		if (attempt.status() == PaymentStatus.CREATED || attempt.status() == PaymentStatus.UNKNOWN
			|| (attempt.status() == PaymentStatus.PENDING && attempt.checkoutUrl() == null)) {
			attempt = reconcileAttempt(attempt, nowSupplier);
		}
		if (attempt.status() == PaymentStatus.SUCCEEDED) {
			PaymentSummary current = transactions.loadPaymentSummary(customerId, bookingId, nowSupplier.get());
			return new PaymentSummary(bookingId, current.bookingStatus(), attempt, current.refund(), prepared.created());
		}
		return new PaymentSummary(booking.id(), booking.statusAt(nowSupplier.get()), attempt, null, prepared.created());
	}

	private Optional<PaymentAttempt> dispatchCheckout(PaymentAttempt attempt, boolean replay, Instant now) {
		Optional<Instant> deadline = transactions.prepareCheckoutDispatch(attempt, replay, now);
		if (deadline.isEmpty()) {
			return Optional.empty();
		}
		CreateCheckoutCommand command = new CreateCheckoutCommand(
			attempt.id(),
			attempt.merchantReference(),
			attempt.amount(),
			attempt.currency(),
			attempt.bookingId(),
			deadline.get());

		CheckoutSession session;
		try {
			session = gateway.createCheckout(command);
		} catch (PaymentGatewayException e) {
			if (!replay && e.errorType() == PaymentGatewayErrorType.TERMINAL_FAILURE) {
				return Optional.of(transactions.recordCheckoutFailed(attempt.id(), e.errorCode(), e.getMessage(), now));
			}
			// A lost or malformed response cannot establish whether the provider accepted the order.
			return Optional.of(transactions.recordCheckoutUnknown(attempt.id(), e.errorCode(), e.getMessage(), now));
		} catch (RuntimeException e) {
			return Optional.of(transactions.recordCheckoutUnknown(attempt.id(), "GATEWAY_UNEXPECTED_ERROR", e.getMessage(), now));
		}
		return Optional.of(transactions.recordCheckoutPending(attempt.id(), session, now));
	}

	public byte[] checkoutQr(UUID customerId, UUID bookingId, Instant now) {
		return transactions.findCheckoutQr(customerId, bookingId, now)
			.orElseThrow(() -> new NotFoundException("No active QR for this booking"));
	}

	public PaymentSummary getPayment(UUID customerId, UUID bookingId, Instant now) {
		return transactions.loadPaymentSummary(customerId, bookingId, now);
	}

	public PaymentAttempt reconcileAttempt(UUID attemptId, Instant now) {
		return reconcileAttempt(attemptId, () -> now);
	}

	public PaymentAttempt reconcileAttempt(UUID attemptId, Supplier<Instant> nowSupplier) {
		PaymentAttempt attempt = transactions.findAttemptById(attemptId)
			.orElseThrow(() -> new PaymentNotFoundException("Payment attempt not found"));
		return reconcileAttempt(attempt, nowSupplier);
	}

	private PaymentAttempt reconcileAttempt(PaymentAttempt attempt, Supplier<Instant> nowSupplier) {
		if (attempt.status().isTerminal() || !gateway.providerCode().equals(attempt.provider())) {
			return attempt;
		}
		if (attempt.status() == PaymentStatus.CREATED) {
			Optional<PaymentAttempt> dispatched = dispatchCheckout(attempt, false, nowSupplier.get());
			if (dispatched.isPresent()) {
				return dispatched.get();
			}
			attempt = transactions.findAttemptById(attempt.id()).orElseThrow();
			if (attempt.status().isTerminal()) {
				return attempt;
			}
		}

		ProviderPaymentStatus queried;
		try {
			queried = gateway.queryPayment(attempt.merchantReference(), attempt.providerReference());
		} catch (RuntimeException unavailable) {
			// Leave the financial state untouched but rotate failures behind other queued attempts.
			String code = unavailable instanceof PaymentGatewayException failure ? failure.errorCode() : "QUERY_UNVERIFIED";
			queried = new ProviderPaymentStatus(attempt.provider(), attempt.merchantReference(), null, null,
				PaymentStatus.UNKNOWN, 0, attempt.currency(), null, code, "No verified gateway response");
		}
		if (gateway.supportsCheckoutReplay() && attempt.checkoutUrl() == null
			&& (queried.normalizedStatus() == PaymentStatus.UNKNOWN || queried.normalizedStatus() == PaymentStatus.PENDING)) {
			Optional<PaymentAttempt> resumed = dispatchCheckout(attempt, true, nowSupplier.get());
			if (resumed.isPresent()) {
				return resumed.get();
			}
		}
		return transactions.applyProviderQueryStatus(attempt.id(), queried, nowSupplier);
	}

	public WebhookProcessingResult handleWebhook(String provider, RawWebhookRequest rawRequest,
		Supplier<Instant> nowSupplier) {
		return transactions.applyWebhookNotification(verifyNotification(provider, rawRequest), nowSupplier);
	}

	private VerifiedPaymentNotification verifyNotification(String provider, RawWebhookRequest rawRequest) {
		String normalizedProvider = provider == null ? "" : provider.trim().toLowerCase();
		if (!gateway.providerCode().equalsIgnoreCase(normalizedProvider)) {
			throw new NotFoundException("Unsupported payment provider: " + provider);
		}
		return gateway.verifyAndParseWebhook(rawRequest, transactions::findAttemptByReference);
	}

	public int reconcileStaleAttempts(Instant staleBefore, int batchSize, Supplier<Instant> nowSupplier) {
		List<UUID> ids = transactions.findStaleAttemptIds(gateway.providerCode(), staleBefore, batchSize);
		int processed = 0;
		for (UUID id : ids) {
			reconcileAttempt(id, nowSupplier);
			processed++;
		}
		return processed;
	}

}
