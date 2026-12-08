package vn.edu.uet.cinema.business.payment;

/** Raised when an incoming webhook fails provider signature or authenticity verification. */
public class InvalidWebhookSignatureException extends RuntimeException {

	public InvalidWebhookSignatureException(String message) {
		super(message);
	}
}
