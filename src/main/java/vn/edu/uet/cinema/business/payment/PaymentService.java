package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import vn.edu.uet.cinema.business.booking.Booking;

/**
 * Framework-free orchestration for checkout initiation, idempotent retry, UNKNOWN recovery, and status retrieval.
 * All external HTTP calls to {@link PaymentGateway} happen strictly outside database transactions.
 */
public class PaymentService {

	private final PaymentTransactionPort transactions;
	private final PaymentGateway gateway;
	private final String returnUrl;
	private final String webhookBaseUrl;

	public PaymentService(PaymentTransactionPort transactions, PaymentGateway gateway, String returnUrl,
		String webhookBaseUrl) {
		this.transactions = Objects.requireNonNull(transactions, "transactions is required");
		this.gateway = Objects.requireNonNull(gateway, "gateway is required");
		this.returnUrl = Objects.requireNonNull(returnUrl, "returnUrl is required");
		this.webhookBaseUrl = normalizeBaseUrl(Objects.requireNonNull(webhookBaseUrl, "webhookBaseUrl is required"));
	}

	public PaymentSummary initiatePayment(UUID customerId, UUID bookingId, Instant now) {
		PrepareAttemptResult prepared = transactions.prepareAttempt(customerId, bookingId, gateway.providerCode(), now);
		PaymentAttempt attempt = prepared.attempt();
		Booking booking = prepared.booking();

		if (!prepared.created()) {
			if (attempt.status() == PaymentStatus.UNKNOWN) {
				attempt = queryAndReconcile(attempt, now);
			}
			return new PaymentSummary(booking.id(), booking.statusAt(now), attempt, null, false);
		}

		String webhookUrl = webhookBaseUrl + "/api/payments/webhook/" + gateway.providerCode();
		CreateCheckoutCommand command = new CreateCheckoutCommand(
			attempt.id(),
			attempt.merchantReference(),
			attempt.amount(),
			attempt.currency(),
			"Cinema booking " + booking.id(),
			returnUrl,
			webhookUrl,
			booking.expiresAt());

		try {
			CheckoutSession session = gateway.createCheckout(command);
			PaymentAttempt updated = transactions.recordCheckoutPending(
				attempt.id(),
				session.providerReference(),
				session.checkoutUrl(),
				session.checkoutExpiresAt(),
				now);
			return new PaymentSummary(booking.id(), booking.statusAt(now), updated, null, true);
		} catch (PaymentGatewayException e) {
			PaymentAttempt updated = switch (e.errorType()) {
				case TERMINAL_FAILURE, INVALID_PAYLOAD, INVALID_SIGNATURE -> transactions.recordCheckoutFailed(
					attempt.id(), e.errorCode(), e.getMessage(), now);
				case TIMEOUT_UNKNOWN, RETRYABLE_FAILURE -> transactions.recordCheckoutUnknown(
					attempt.id(), e.errorCode(), e.getMessage(), now);
			};
			return new PaymentSummary(booking.id(), booking.statusAt(now), updated, null, true);
		} catch (RuntimeException e) {
			PaymentAttempt updated = transactions.recordCheckoutUnknown(
				attempt.id(), "GATEWAY_UNEXPECTED_ERROR", e.getMessage(), now);
			return new PaymentSummary(booking.id(), booking.statusAt(now), updated, null, true);
		}
	}

	public PaymentSummary getPayment(UUID customerId, UUID bookingId, Instant now) {
		return transactions.loadPaymentSummary(customerId, bookingId, now);
	}

	public PaymentAttempt reconcileAttempt(UUID attemptId, Instant now) {
		PaymentAttempt attempt = transactions.findAttemptById(attemptId)
			.orElseThrow(() -> new PaymentNotFoundException("Payment attempt not found"));
		if (attempt.status() != PaymentStatus.UNKNOWN && attempt.status() != PaymentStatus.PENDING) {
			return attempt;
		}
		return queryAndReconcile(attempt, now);
	}

	private PaymentAttempt queryAndReconcile(PaymentAttempt attempt, Instant now) {
		try {
			ProviderPaymentStatus queried = gateway.queryPayment(
				attempt.merchantReference(), attempt.providerReference());
			return switch (queried.normalizedStatus()) {
				case PENDING -> {
					String checkoutUrl = attempt.checkoutUrl() != null
						? attempt.checkoutUrl()
						: fallbackCheckoutUrl(attempt.merchantReference());
					yield transactions.recordCheckoutPending(
						attempt.id(),
						queried.providerReference(),
						checkoutUrl,
						attempt.checkoutExpiresAt(),
						now);
				}
				case FAILED -> transactions.recordCheckoutFailed(
					attempt.id(), queried.rawCode(), queried.rawMessage(), now);
				case EXPIRED -> transactions.recordCheckoutExpired(
					attempt.id(), queried.rawCode(), queried.rawMessage(), now);
				case CREATED, UNKNOWN, SUCCEEDED -> attempt;
			};
		} catch (RuntimeException e) {
			return attempt;
		}
	}

	private static String fallbackCheckoutUrl(String merchantReference) {
		return null;
	}

	private static String normalizeBaseUrl(String baseUrl) {
		return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
	}
}
