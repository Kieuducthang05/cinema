package vn.edu.uet.cinema.persistence.payment;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface RefundRequestEntityRepository extends JpaRepository<RefundRequestEntity, UUID> {

	Optional<RefundRequestEntity> findByPaymentAttemptId(UUID paymentAttemptId);

	Optional<RefundRequestEntity> findByBookingId(UUID bookingId);
}
