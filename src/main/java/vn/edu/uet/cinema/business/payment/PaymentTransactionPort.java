package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Outbound transaction boundary for B3/B4 payment operations so {@link PaymentService} stays framework-free.
 */
public interface PaymentTransactionPort {

	PrepareAttemptResult prepareAttempt(UUID customerId, UUID bookingId, String provider, Instant now);

	/** Commit the dispatch decision before network I/O. A deadline is returned only for a payable hold. */
	Optional<Instant> prepareCheckoutDispatch(PaymentAttempt attempt, boolean replay, Instant now);

	PaymentAttempt recordCheckoutPending(UUID attemptId, CheckoutSession checkout, Instant now);

	Optional<byte[]> findCheckoutQr(UUID customerId, UUID bookingId, Instant now);

	PaymentAttempt recordCheckoutUnknown(UUID attemptId, String errorCode, String errorMessage, Instant now);

	PaymentAttempt recordCheckoutFailed(UUID attemptId, String errorCode, String errorMessage, Instant now);

	PaymentSummary loadPaymentSummary(UUID customerId, UUID bookingId, Instant now);

	Optional<PaymentAttempt> findAttemptByReference(String reference);

	Optional<PaymentAttempt> findAttemptById(UUID attemptId);

	WebhookProcessingResult applyWebhookNotification(VerifiedPaymentNotification notification,
		Supplier<Instant> nowSupplier);

	PaymentAttempt applyProviderQueryStatus(UUID attemptId, ProviderPaymentStatus status,
		Supplier<Instant> nowSupplier);

	List<UUID> findStaleAttemptIds(String provider, Instant updatedBefore, int limit);
}
