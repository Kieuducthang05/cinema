package vn.edu.uet.cinema.business.payment;

/** Lifecycle of a single payment attempt against a payment provider. */
public enum PaymentStatus {
	CREATED,
	PENDING,
	UNKNOWN,
	SUCCEEDED,
	FAILED,
	EXPIRED;

	/** True when this attempt still blocks opening another attempt for the same booking. */
	public boolean isActiveOrSucceeded() {
		return this == CREATED || this == PENDING || this == UNKNOWN || this == SUCCEEDED;
	}

	/** True when no further state transition is allowed. */
	public boolean isTerminal() {
		return this == SUCCEEDED || this == FAILED || this == EXPIRED;
	}
}
