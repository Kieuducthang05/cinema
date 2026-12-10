package vn.edu.uet.cinema.business.payment;

import java.util.Objects;

/** Raised by a {@link PaymentGateway} adapter when a provider call fails or times out. */
public class PaymentGatewayException extends RuntimeException {

	private final PaymentGatewayErrorType errorType;
	private final String errorCode;

	public PaymentGatewayException(PaymentGatewayErrorType errorType, String errorCode, String message) {
		super(message);
		this.errorType = Objects.requireNonNull(errorType, "errorType is required");
		this.errorCode = errorCode;
	}

	public PaymentGatewayException(PaymentGatewayErrorType errorType, String errorCode, String message, Throwable cause) {
		super(message, cause);
		this.errorType = Objects.requireNonNull(errorType, "errorType is required");
		this.errorCode = errorCode;
	}

	public PaymentGatewayErrorType errorType() {
		return errorType;
	}

	public String errorCode() {
		return errorCode;
	}
}
