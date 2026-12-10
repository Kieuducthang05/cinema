package vn.edu.uet.cinema.persistence.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import vn.edu.uet.cinema.business.payment.RefundReason;
import vn.edu.uet.cinema.business.payment.RefundRequest;
import vn.edu.uet.cinema.business.payment.RefundStatus;

@Entity
@Table(name = "refund_request")
class RefundRequestEntity {

	@Id
	private UUID id;

	@Column(name = "booking_id", nullable = false)
	private UUID bookingId;

	@Column(name = "payment_attempt_id", nullable = false)
	private UUID paymentAttemptId;

	@Column(nullable = false, length = 30)
	private String provider;

	@Column(name = "idempotency_key", nullable = false, length = 64)
	private String idempotencyKey;

	@Column(name = "provider_refund_id", length = 128)
	private String providerRefundId;

	@Column(nullable = false)
	private long amount;

	@Column(nullable = false, length = 3)
	private String currency;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private RefundReason reason;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private RefundStatus status;

	@Column(name = "attempt_count", nullable = false)
	private int attemptCount;

	@Column(name = "next_attempt_at", nullable = false)
	private Instant nextAttemptAt;

	@Column(name = "lease_token")
	private UUID leaseToken;

	@Column(name = "lease_expires_at")
	private Instant leaseExpiresAt;

	@Column(name = "last_error", columnDefinition = "text")
	private String lastError;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected RefundRequestEntity() {
	}

	static RefundRequestEntity from(RefundRequest request) {
		RefundRequestEntity entity = new RefundRequestEntity();
		entity.id = request.id();
		entity.bookingId = request.bookingId();
		entity.paymentAttemptId = request.paymentAttemptId();
		entity.provider = request.provider();
		entity.idempotencyKey = request.idempotencyKey();
		entity.providerRefundId = request.providerRefundId();
		entity.amount = request.amount();
		entity.currency = request.currency();
		entity.reason = request.reason();
		entity.status = request.status();
		entity.attemptCount = request.attemptCount();
		entity.nextAttemptAt = truncateMicros(request.nextAttemptAt());
		entity.leaseToken = request.leaseToken();
		entity.leaseExpiresAt = truncateMicros(request.leaseExpiresAt());
		entity.lastError = request.lastError();
		entity.createdAt = truncateMicros(request.createdAt());
		entity.updatedAt = truncateMicros(request.updatedAt());
		return entity;
	}

	RefundRequest toDomain() {
		return new RefundRequest(
			id, bookingId, paymentAttemptId, provider, idempotencyKey, providerRefundId,
			amount, currency, reason, status, attemptCount, nextAttemptAt,
			leaseToken, leaseExpiresAt, lastError, createdAt, updatedAt);
	}

	private static Instant truncateMicros(Instant value) {
		return value == null ? null : value.truncatedTo(ChronoUnit.MICROS);
	}
}
