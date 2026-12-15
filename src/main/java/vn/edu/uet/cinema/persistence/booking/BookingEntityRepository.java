package vn.edu.uet.cinema.persistence.booking;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface BookingEntityRepository extends JpaRepository<BookingEntity, UUID> {

	/** One statement snapshot, including Seats, also safe after the query's EntityManager is closed. */
	@Query("select distinct b from BookingEntity b left join fetch b.seats where b.id = :id")
	Optional<BookingEntity> findWithSeatsById(UUID id);

	@Query("""
		select distinct b from BookingEntity b left join fetch b.seats where b.customerId = :customerId
		and b.status = vn.edu.uet.cinema.business.booking.BookingStatus.PENDING and b.expiresAt > :now
		""")
	Optional<BookingEntity> findLivePending(UUID customerId, Instant now);

	@Query("""
		select b.id from BookingEntity b where b.customerId = :customerId
		and b.status = vn.edu.uet.cinema.business.booking.BookingStatus.PENDING and b.expiresAt > :now
		""")
	Optional<UUID> findLivePendingId(UUID customerId, Instant now);

	@Query("""
		select distinct b from BookingEntity b left join fetch b.seats
		where b.customerId = :customerId order by b.createdAt desc
		""")
	List<BookingEntity> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);

	/** The conditional update of ADR 0004: only a live Hold can be paid. */
	@Modifying
	@Query(nativeQuery = true, value = """
		update booking set status = 'CONFIRMED' where id = :id and status = 'PENDING' and expires_at > :now
		""")
	int confirm(UUID id, Instant now);

	/** Marks a Pending Booking as CANCELLED; caller releases its booked_seat rows in the same transaction. */
	@Modifying
	@Query(nativeQuery = true, value = "update booking set status = 'CANCELLED' where id = :id and status = 'PENDING'")
	int cancelPendingBooking(UUID id);

	@Modifying
	@Query(nativeQuery = true, value = "delete from booked_seat where booking_id = :bookingId")
	void releaseBookedSeats(UUID bookingId);

	@Modifying
	@Query(nativeQuery = true, value = """
		insert into booked_seat (booking_id, showtime_id, seat_id, price)
		select booking_id, showtime_id, seat_id, price from booking_item where booking_id = :bookingId order by seat_id
		""")
	void insertBookedSeats(UUID bookingId);

	/**
	 * Holds the Showtime row until commit, so a cancel waits for this Booking and then cancels it, or has already
	 * committed and is seen here. Null if the Showtime does not exist.
	 */
	@Query(nativeQuery = true, value = "select status from showtime where id = :showtimeId for share")
	String lockShowtimeStatus(UUID showtimeId);

	/**
	 * Marks lapsed Holds on these Seats and the Customer's own lapsed Hold as EXPIRED, and releases their
	 * booked_seat occupancy in one atomic statement while keeping booking and booking_item history intact.
	 */
	@Modifying
	@Query(nativeQuery = true, value = """
		with expired as (
			update booking b set status = 'EXPIRED'
			where b.status = 'PENDING' and b.expires_at <= :now
			and (b.customer_id = :customerId or b.id in (select s.booking_id from booked_seat s
				where s.showtime_id = :showtimeId and s.seat_id in (:seatIds)))
			returning b.id
		)
		delete from booked_seat bs using expired e where bs.booking_id = e.id
		""")
	void expireLapsedHolds(UUID customerId, UUID showtimeId, Collection<UUID> seatIds, Instant now);

	@Query(nativeQuery = true, value = """
		select s.seat_id as seatId, b.status as status from booking b join booked_seat s on s.booking_id = b.id
		where b.showtime_id = :showtimeId
		and (b.status = 'CONFIRMED' or (b.status = 'PENDING' and b.expires_at > :now))
		""")
	List<OccupiedSeat> findOccupiedSeats(UUID showtimeId, Instant now);

	/** After a failed insert, only the requested Seats can explain the conflict. */
	@Query(nativeQuery = true, value = """
		select s.seat_id from booked_seat s join booking b on b.id = s.booking_id
		where s.showtime_id = :showtimeId and s.seat_id in (:seatIds)
		and (b.status = 'CONFIRMED' or (b.status = 'PENDING' and b.expires_at > :now))
		""")
	List<UUID> findOccupiedSeatIds(UUID showtimeId, Collection<UUID> seatIds, Instant now);

	interface OccupiedSeat {

		UUID getSeatId();

		String getStatus();
	}
}
