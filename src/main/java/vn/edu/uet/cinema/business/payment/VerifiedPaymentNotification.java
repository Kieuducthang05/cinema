package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.Objects;

/** Normalized and signature-verified payment notification produced by a {@link PaymentGateway}. */
public record VerifiedPaymentNotification(
	String provider,
	String eventId,
	String merchantReference,
	String providerReference,
	String providerTransactionId,
	PaymentStatus normalizedStatus,
	long amount,
	String currency,
	Instant providerOccurredAt,
	String sanitizedPayload
) {

	public VerifiedPaymentNotification {
		if (provider == null || provider.isBlank()) {
			throw new IllegalArgumentException("provider must not be blank");
		}
		if (eventId == null || eventId.isBlank()) {
			throw new IllegalArgumentException("eventId must not be blank");
		}
		if (merchantReference == null || merchantReference.isBlank()) {
			throw new IllegalArgumentException("merchantReference must not be blank");
		}
		Objects.requireNonNull(normalizedStatus, "normalizedStatus is required");
	}
}
