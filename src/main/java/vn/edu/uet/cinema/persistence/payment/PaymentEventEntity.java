package vn.edu.uet.cinema.persistence.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import vn.edu.uet.cinema.business.payment.PaymentEvent;
import vn.edu.uet.cinema.business.payment.PaymentEventOutcome;
import vn.edu.uet.cinema.business.payment.PaymentStatus;

@Entity
@Table(name = "payment_event")
class PaymentEventEntity {

	@Id
	private UUID id;

	@Column(nullable = false, length = 30)
	private String provider;

	@Column(name = "event_id", nullable = false, length = 128)
	private String eventId;

	@Column(name = "payment_attempt_id")
	private UUID paymentAttemptId;

	@Column(name = "merchant_reference", length = 64)
	private String merchantReference;

	@Column(name = "provider_transaction_id", length = 128)
	private String providerTransactionId;

	@Enumerated(EnumType.STRING)
	@Column(name = "normalized_status", nullable = false, length = 20)
	private PaymentStatus normalizedStatus;

	@Enumerated(EnumType.STRING)
	@Column(name = "processing_outcome", nullable = false, length = 32)
	private PaymentEventOutcome processingOutcome;

	@Column(name = "sanitized_payload", columnDefinition = "text")
	private String sanitizedPayload;

	@Column(name = "received_at", nullable = false)
	private Instant receivedAt;

	@Column(name = "processed_at")
	private Instant processedAt;

	protected PaymentEventEntity() {
	}

	PaymentEvent toDomain() {
		return new PaymentEvent(
			id, provider, eventId, paymentAttemptId, merchantReference, providerTransactionId,
			normalizedStatus, processingOutcome, sanitizedPayload, receivedAt, processedAt);
	}
}
