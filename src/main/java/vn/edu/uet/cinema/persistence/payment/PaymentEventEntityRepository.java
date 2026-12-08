package vn.edu.uet.cinema.persistence.payment;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface PaymentEventEntityRepository extends JpaRepository<PaymentEventEntity, UUID> {

	@Modifying
	@Query(nativeQuery = true, value = """
		insert into payment_event (
			id, provider, event_id, payment_attempt_id, merchant_reference, provider_transaction_id,
			normalized_status, processing_outcome, sanitized_payload, received_at, processed_at
		) values (
			:id, :provider, :eventId, :paymentAttemptId, :merchantReference, :providerTransactionId,
			:normalizedStatus, :processingOutcome, :sanitizedPayload, :receivedAt, :processedAt
		)
		on conflict (provider, event_id) do nothing
		""")
	int insertIfAbsent(
		UUID id,
		String provider,
		String eventId,
		UUID paymentAttemptId,
		String merchantReference,
		String providerTransactionId,
		String normalizedStatus,
		String processingOutcome,
		String sanitizedPayload,
		Instant receivedAt,
		Instant processedAt
	);

	Optional<PaymentEventEntity> findByProviderAndEventId(String provider, String eventId);
}
