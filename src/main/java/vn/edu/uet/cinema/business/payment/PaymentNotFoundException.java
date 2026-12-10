package vn.edu.uet.cinema.business.payment;

import vn.edu.uet.cinema.business.NotFoundException;

/** Raised when a booking exists for the customer but has no payment attempt yet. */
public class PaymentNotFoundException extends NotFoundException {

	public static final String ERROR_CODE = "PAYMENT_NOT_FOUND";

	public PaymentNotFoundException(String message) {
		super(message);
	}

	public String errorCode() {
		return ERROR_CODE;
	}
}
