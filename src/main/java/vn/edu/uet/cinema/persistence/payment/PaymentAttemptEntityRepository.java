package vn.edu.uet.cinema.persistence.payment;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface PaymentAttemptEntityRepository extends JpaRepository<PaymentAttemptEntity, UUID> {

	@Query("""
		select p from PaymentAttemptEntity p
		where p.bookingId = :bookingId
		and p.status in (
			vn.edu.uet.cinema.business.payment.PaymentStatus.CREATED,
			vn.edu.uet.cinema.business.payment.PaymentStatus.PENDING,
			vn.edu.uet.cinema.business.payment.PaymentStatus.UNKNOWN,
			vn.edu.uet.cinema.business.payment.PaymentStatus.SUCCEEDED
		)
		""")
	Optional<PaymentAttemptEntity> findActiveByBookingId(UUID bookingId);

	Optional<PaymentAttemptEntity> findFirstByBookingIdOrderByCreatedAtDesc(UUID bookingId);

	Optional<PaymentAttemptEntity> findByMerchantReference(String merchantReference);
}
