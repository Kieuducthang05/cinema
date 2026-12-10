package vn.edu.uet.cinema.business.payment;

/** Normalized classification of failures returned by a payment gateway adapter. */
public enum PaymentGatewayErrorType {
	TIMEOUT_UNKNOWN,
	RETRYABLE_FAILURE,
	TERMINAL_FAILURE,
	INVALID_SIGNATURE,
	INVALID_PAYLOAD
}
