package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.UUID;
import vn.edu.uet.cinema.business.booking.BookingStatus;

/**
 * Authoritative payment and optional refund snapshot for a customer's booking.
 */
public record PaymentSummary(
	UUID bookingId,
	BookingStatus bookingStatus,
	PaymentAttempt attempt,
	RefundRequest refund,
	boolean created
) {
	public String activeCheckoutUrl(Instant now) {
		if (bookingStatus != BookingStatus.PENDING || attempt.status() != PaymentStatus.PENDING
			|| attempt.checkoutExpiresAt() == null || !now.isBefore(attempt.checkoutExpiresAt())) {
			return null;
		}
		return attempt.checkoutUrl();
	}
}
