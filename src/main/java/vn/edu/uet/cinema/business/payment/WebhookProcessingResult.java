package vn.edu.uet.cinema.business.payment;

import java.util.UUID;

/**
 * Result of processing a verified webhook/IPN notification inside the durable inbox transaction.
 */
public record WebhookProcessingResult(
	String provider,
	String eventId,
	PaymentEventOutcome outcome,
	UUID paymentAttemptId,
	UUID bookingId
) {
}
