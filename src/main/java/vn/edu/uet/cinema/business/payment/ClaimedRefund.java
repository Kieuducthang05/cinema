package vn.edu.uet.cinema.business.payment;

/**
 * A claimed {@link RefundRequest} paired with its parent attempt's merchant/provider references for gateway execution.
 */
public record ClaimedRefund(
	RefundRequest refund,
	String merchantReference,
	String providerTransactionId,
	String providerReference
) {
}
