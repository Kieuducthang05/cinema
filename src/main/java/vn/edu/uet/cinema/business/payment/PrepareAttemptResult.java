package vn.edu.uet.cinema.business.payment;

import vn.edu.uet.cinema.business.booking.Booking;

/**
 * Result of Tx1 preparing or reusing an active payment attempt before calling the payment gateway.
 */
public record PrepareAttemptResult(
	Booking booking,
	PaymentAttempt attempt,
	boolean created
) {
}
