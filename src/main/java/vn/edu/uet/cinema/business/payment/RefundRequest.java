package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.UUID;

/** Domain snapshot of a full-refund job stored in PostgreSQL (B2 groundwork). */
public record RefundRequest(
	UUID id,
	UUID bookingId,
	UUID paymentAttemptId,
	String provider,
	String idempotencyKey,
	String providerRefundId,
	long amount,
	String currency,
	RefundReason reason,
	RefundStatus status,
	int attemptCount,
	Instant nextAttemptAt,
	UUID leaseToken,
	Instant leaseExpiresAt,
	String lastError,
	Instant createdAt,
	Instant updatedAt
) {
}
