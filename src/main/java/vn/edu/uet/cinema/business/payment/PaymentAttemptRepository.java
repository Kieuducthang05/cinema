package vn.edu.uet.cinema.business.payment;

import java.util.Optional;
import java.util.UUID;

/**
 * Outbound persistence port for payment attempts (B2/B3 groundwork).
 */
public interface PaymentAttemptRepository {

	Optional<PaymentAttempt> findById(UUID id);

	Optional<PaymentAttempt> findActiveByBookingId(UUID bookingId);

	Optional<PaymentAttempt> findLatestByBookingId(UUID bookingId);

	Optional<PaymentAttempt> findByMerchantReference(String merchantReference);

	PaymentAttempt save(PaymentAttempt attempt);
}
