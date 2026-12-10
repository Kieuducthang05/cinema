package vn.edu.uet.cinema.business.booking;

/**
 * PENDING, CONFIRMED, EXPIRED, CANCELLED and REFUNDED (legacy Phase 1 compatibility) are stored.
 * A PENDING Booking past its {@code expiresAt} is also reported as EXPIRED by {@link Booking#statusAt}.
 */
public enum BookingStatus {
	PENDING, CONFIRMED, EXPIRED, CANCELLED, REFUNDED
}
