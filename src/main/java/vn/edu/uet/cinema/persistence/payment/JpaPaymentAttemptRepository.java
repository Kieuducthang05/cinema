package vn.edu.uet.cinema.persistence.payment;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.uet.cinema.business.payment.PaymentAttempt;
import vn.edu.uet.cinema.business.payment.PaymentAttemptRepository;

@Repository
class JpaPaymentAttemptRepository implements PaymentAttemptRepository {

	private final PaymentAttemptEntityRepository jpa;

	JpaPaymentAttemptRepository(PaymentAttemptEntityRepository jpa) {
		this.jpa = jpa;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<PaymentAttempt> findById(UUID id) {
		return jpa.findById(id).map(PaymentAttemptEntity::toDomain);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<PaymentAttempt> findActiveByBookingId(UUID bookingId) {
		return jpa.findActiveByBookingId(bookingId).map(PaymentAttemptEntity::toDomain);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<PaymentAttempt> findLatestByBookingId(UUID bookingId) {
		return jpa.findFirstByBookingIdOrderByCreatedAtDesc(bookingId).map(PaymentAttemptEntity::toDomain);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<PaymentAttempt> findByMerchantReference(String merchantReference) {
		return jpa.findByMerchantReference(merchantReference).map(PaymentAttemptEntity::toDomain);
	}

	@Override
	@Transactional
	public PaymentAttempt save(PaymentAttempt attempt) {
		return jpa.saveAndFlush(PaymentAttemptEntity.from(attempt)).toDomain();
	}
}
