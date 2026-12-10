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
import vn.edu.uet.cinema.business.payment.PaymentAttempt;
import vn.edu.uet.cinema.business.payment.PaymentStatus;

@Entity
@Table(name = "payment_attempt")
class PaymentAttemptEntity {

	@Id
	private UUID id;

	@Column(name = "booking_id", nullable = false)
	private UUID bookingId;

	@Column(nullable = false, length = 30)
	private String provider;

	@Column(name = "merchant_reference", nullable = false, length = 64)
	private String merchantReference;

	@Column(name = "provider_reference", length = 128)
	private String providerReference;

	@Column(name = "provider_transaction_id", length = 128)
	private String providerTransactionId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private PaymentStatus status;

	@Column(nullable = false)
	private long amount;

	@Column(nullable = false, length = 3)
	private String currency;

	@Column(name = "checkout_url", columnDefinition = "text")
	private String checkoutUrl;

	@Column(name = "checkout_expires_at")
	private Instant checkoutExpiresAt;

	@Column(name = "provider_paid_at")
	private Instant providerPaidAt;

	@Column(name = "last_error_code", length = 64)
	private String lastErrorCode;

	@Column(name = "last_error_message", columnDefinition = "text")
	private String lastErrorMessage;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected PaymentAttemptEntity() {
	}

	static PaymentAttemptEntity from(PaymentAttempt attempt) {
		PaymentAttemptEntity entity = new PaymentAttemptEntity();
		entity.id = attempt.id();
		entity.bookingId = attempt.bookingId();
		entity.provider = attempt.provider();
		entity.merchantReference = attempt.merchantReference();
		entity.providerReference = attempt.providerReference();
		entity.providerTransactionId = attempt.providerTransactionId();
		entity.status = attempt.status();
		entity.amount = attempt.amount();
		entity.currency = attempt.currency();
		entity.checkoutUrl = attempt.checkoutUrl();
		entity.checkoutExpiresAt = truncateMicros(attempt.checkoutExpiresAt());
		entity.providerPaidAt = truncateMicros(attempt.providerPaidAt());
		entity.lastErrorCode = attempt.lastErrorCode();
		entity.lastErrorMessage = attempt.lastErrorMessage();
		entity.createdAt = truncateMicros(attempt.createdAt());
		entity.updatedAt = truncateMicros(attempt.updatedAt());
		return entity;
	}

	PaymentAttempt toDomain() {
		return new PaymentAttempt(
			id, bookingId, provider, merchantReference, providerReference, providerTransactionId,
			status, amount, currency, checkoutUrl, checkoutExpiresAt, providerPaidAt,
			lastErrorCode, lastErrorMessage, createdAt, updatedAt);
	}

	private static Instant truncateMicros(Instant value) {
		return value == null ? null : value.truncatedTo(ChronoUnit.MICROS);
	}
}
