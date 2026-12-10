package vn.edu.uet.cinema.persistence.payment;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.uet.cinema.business.payment.RefundRequest;
import vn.edu.uet.cinema.business.payment.RefundRequestRepository;

@Repository
class JpaRefundRequestRepository implements RefundRequestRepository {

	private final RefundRequestEntityRepository jpa;

	JpaRefundRequestRepository(RefundRequestEntityRepository jpa) {
		this.jpa = jpa;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<RefundRequest> findById(UUID id) {
		return jpa.findById(id).map(RefundRequestEntity::toDomain);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<RefundRequest> findByPaymentAttemptId(UUID paymentAttemptId) {
		return jpa.findByPaymentAttemptId(paymentAttemptId).map(RefundRequestEntity::toDomain);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<RefundRequest> findByBookingId(UUID bookingId) {
		return jpa.findByBookingId(bookingId).map(RefundRequestEntity::toDomain);
	}

	@Override
	@Transactional
	public RefundRequest save(RefundRequest request) {
		return jpa.saveAndFlush(RefundRequestEntity.from(request)).toDomain();
	}
}
