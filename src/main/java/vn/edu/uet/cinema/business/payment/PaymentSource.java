package vn.edu.uet.cinema.business.payment;

/** Distinguishes Phase 2 gateway-backed bookings from Phase 1 simulated bookings. */
public enum PaymentSource {
	GATEWAY,
	LEGACY_SIMULATED
}
