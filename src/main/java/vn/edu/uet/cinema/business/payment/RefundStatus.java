package vn.edu.uet.cinema.business.payment;

/** Lifecycle of an asynchronous full-refund request. */
public enum RefundStatus {
	REQUESTED,
	PROCESSING,
	SUCCEEDED,
	FAILED
}
