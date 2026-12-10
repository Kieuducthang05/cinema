package vn.edu.uet.cinema.business.booking;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository {

	Optional<Booking> findById(UUID id);

	/** Newest first. */
	List<Booking> findByCustomer(UUID customerId);

	/** The Customer's Pending Booking whose Hold is still running at {@code now}. */
	Optional<Booking> findLivePending(UUID customerId, Instant now);

	/** Only the id is needed by the pre-insert guard; adapters may avoid loading the Booking's Seats. */
	default Optional<UUID> findLivePendingId(UUID customerId, Instant now) {
		return findLivePending(customerId, now).map(Booking::id);
	}

	/**
	 * Inserts a new Booking after expiring, in the same transaction, the lapsed Holds (as of {@code now}) on its
	 * Seats and the Customer's own lapsed Pending Booking (releasing their seat occupancy while keeping history).
	 * A transaction that loses a deadlock is retried once.
	 *
	 * @throws SeatsTakenException naming the requested Seats that are HELD or SOLD
	 * @throws vn.edu.uet.cinema.business.ConflictException if the Showtime is Cancelled, the Customer already has a
	 * Pending Booking, or the retry lost a deadlock too
	 */
	Booking saveNew(Booking booking, Instant now);

	/** Makes the Booking Confirmed if it is Pending with a Hold still running at {@code now}; false otherwise. */
	boolean confirm(UUID id, Instant now);

	/** Cancels the Booking and releases its seat occupancy if it is Pending; false otherwise. */
	boolean cancelPending(UUID id);
}
