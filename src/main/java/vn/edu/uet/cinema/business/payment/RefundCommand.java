package vn.edu.uet.cinema.business.payment;

import java.util.Objects;
import java.util.UUID;

/** Command to request a full refund with a stable idempotency key. */
public record RefundCommand(
	UUID refundRequestId,
	String idempotencyKey,
	String merchantReference,
	String providerTransactionId,
	long amount,
	String currency,
	RefundReason reason,
	String providerReference
) {

	public RefundCommand {
		Objects.requireNonNull(refundRequestId, "refundRequestId is required");
		if (idempotencyKey == null || idempotencyKey.isBlank()) {
			throw new IllegalArgumentException("idempotencyKey must not be blank");
		}
		if (amount <= 0) {
			throw new IllegalArgumentException("amount must be positive");
		}
		if (!"VND".equals(currency)) {
			throw new IllegalArgumentException("currency must be VND");
		}
		Objects.requireNonNull(reason, "reason is required");
	}
}
