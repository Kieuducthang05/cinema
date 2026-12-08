package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.UUID;

/** Domain snapshot of a deduplicated webhook/IPN inbox event (B2 groundwork). */
public record PaymentEvent(
	UUID id,
	String provider,
	String eventId,
	UUID paymentAttemptId,
	String merchantReference,
	String providerTransactionId,
	PaymentStatus normalizedStatus,
	PaymentEventOutcome processingOutcome,
	String sanitizedPayload,
	Instant receivedAt,
	Instant processedAt
) {
}
