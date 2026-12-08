package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.UUID;

/** Domain snapshot of a payment attempt (B2 groundwork). */
public record PaymentAttempt(
	UUID id,
	UUID bookingId,
	String provider,
	String merchantReference,
	String providerReference,
	String providerTransactionId,
	PaymentStatus status,
	long amount,
	String currency,
	String checkoutUrl,
	Instant checkoutExpiresAt,
	Instant providerPaidAt,
	String lastErrorCode,
	String lastErrorMessage,
	Instant createdAt,
	Instant updatedAt
) {
}
