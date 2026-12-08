package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Outbound transaction boundary for B3/B4 payment operations so {@link PaymentService} stays framework-free.
 */
public interface PaymentTransactionPort {

	PrepareAttemptResult prepareAttempt(UUID customerId, UUID bookingId, String provider, Instant now);

	PaymentAttempt recordCheckoutPending(UUID attemptId, String providerReference, String checkoutUrl,
		Instant checkoutExpiresAt, Instant now);

	PaymentAttempt recordCheckoutUnknown(UUID attemptId, String errorCode, String errorMessage, Instant now);

	PaymentAttempt recordCheckoutFailed(UUID attemptId, String errorCode, String errorMessage, Instant now);

	PaymentAttempt recordCheckoutExpired(UUID attemptId, String errorCode, String errorMessage, Instant now);

	PaymentSummary loadPaymentSummary(UUID customerId, UUID bookingId, Instant now);

	Optional<PaymentAttempt> findAttemptById(UUID attemptId);
}
