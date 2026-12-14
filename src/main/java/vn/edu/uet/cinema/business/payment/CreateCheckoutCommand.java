package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Command to initiate a hosted checkout session for a committed {@code PaymentAttempt}. */
public record CreateCheckoutCommand(
	UUID paymentAttemptId,
	String merchantReference,
	long amount,
	String currency,
	UUID bookingId,
	Instant expiresAt
) {

	public CreateCheckoutCommand {
		Objects.requireNonNull(bookingId, "bookingId is required");
		Objects.requireNonNull(paymentAttemptId, "paymentAttemptId is required");
		if (merchantReference == null || merchantReference.isBlank()) {
			throw new IllegalArgumentException("merchantReference must not be blank");
		}
		if (amount <= 0) {
			throw new IllegalArgumentException("amount must be positive");
		}
		if (!"VND".equals(currency)) {
			throw new IllegalArgumentException("currency must be VND");
		}
		Objects.requireNonNull(expiresAt, "expiresAt is required");
	}
}
