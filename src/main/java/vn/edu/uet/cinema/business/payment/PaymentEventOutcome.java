package vn.edu.uet.cinema.business.payment;

/** Processing outcome recorded in the payment event inbox. */
public enum PaymentEventOutcome {
	APPLIED,
	IGNORED_DUPLICATE,
	IGNORED_STALE,
	MISMATCH_REVIEW,
	REJECTED
}
