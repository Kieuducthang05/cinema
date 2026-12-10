package vn.edu.uet.cinema.business.payment;

import java.util.Objects;

/** Normalized result of a refund request or refund status query. */
public record RefundGatewayResult(
	RefundStatus normalizedStatus,
	String providerRefundId,
	boolean retryable,
	String rawCode,
	String rawMessage
) {

	public RefundGatewayResult {
		Objects.requireNonNull(normalizedStatus, "normalizedStatus is required");
	}
}
