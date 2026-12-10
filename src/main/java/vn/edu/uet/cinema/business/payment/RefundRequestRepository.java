package vn.edu.uet.cinema.business.payment;

import java.util.Optional;
import java.util.UUID;

/**
 * Outbound persistence port for full-refund jobs (B2/B5 groundwork).
 */
public interface RefundRequestRepository {

	Optional<RefundRequest> findById(UUID id);

	Optional<RefundRequest> findByPaymentAttemptId(UUID paymentAttemptId);

	Optional<RefundRequest> findByBookingId(UUID bookingId);

	RefundRequest save(RefundRequest request);
}
