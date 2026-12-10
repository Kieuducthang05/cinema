package vn.edu.uet.cinema.persistence.showtime;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ShowtimeEntityRepository extends JpaRepository<ShowtimeEntity, UUID> {

	/** Complete single-statement read, without the inherited CRUD method's surrounding transaction. */
	@Query("select s from ShowtimeEntity s where s.id = :id")
	Optional<ShowtimeEntity> findSnapshotById(UUID id);

	@Query("""
		select s from ShowtimeEntity s where s.startsAt >= :from and s.startsAt < :to
		and s.status <> vn.edu.uet.cinema.business.showtime.ShowtimeStatus.CANCELLED
		and (:cinemaId is null or s.auditoriumId in (select a.id from AuditoriumEntity a where a.cinemaId = :cinemaId))
		and (:movieId is null or s.movieId = :movieId) order by s.startsAt, s.id
		""")
	List<ShowtimeEntity> findStartingBetween(@Param("from") Instant fromInclusive, @Param("to") Instant toExclusive,
		@Param("cinemaId") UUID cinemaId, @Param("movieId") UUID movieId);

	@Query("""
		select case when count(s) > 0 then true else false end from ShowtimeEntity s
		where s.auditoriumId = :auditoriumId and s.startsAt < :endsAt and s.endsAt > :startsAt
		and s.status <> vn.edu.uet.cinema.business.showtime.ShowtimeStatus.CANCELLED
		""")
	boolean existsOverlapping(UUID auditoriumId, Instant startsAt, Instant endsAt);

	@Modifying
	@Query(nativeQuery = true, value = """
		update showtime set status = 'CANCELLED', cancellation_reason = :reason, cancellation_note = :note
		where id = :id and status = 'SCHEDULED' and ends_at > :now
		""")
	int cancel(UUID id, String reason, String note, Instant now);

	/** Expired ones too: they are stored as PENDING. History is preserved; booked_seat is released separately. */
	@Modifying
	@Query(nativeQuery = true, value = """
		update booking set status = 'CANCELLED' where showtime_id = :showtimeId and status = 'PENDING'
		""")
	void cancelPendingBookings(UUID showtimeId);

	@Modifying
	@Query(nativeQuery = true, value = """
		insert into refund_request (
			id, booking_id, payment_attempt_id, provider, idempotency_key,
			amount, currency, reason, status, attempt_count, next_attempt_at,
			created_at, updated_at
		)
		select
			gen_random_uuid(),
			b.id,
			pa.id,
			pa.provider,
			'refund-' || pa.id::text,
			pa.amount,
			pa.currency,
			'SHOWTIME_CANCELLED',
			'REQUESTED',
			0,
			:now,
			:now,
			:now
		from booking b
		join payment_attempt pa on pa.booking_id = b.id
		where b.showtime_id = :showtimeId
		  and b.status = 'CONFIRMED'
		  and b.payment_source = 'GATEWAY'
		  and pa.status = 'SUCCEEDED'
		on conflict (payment_attempt_id) do nothing
		""")
	void createRefundRequestsForConfirmedGatewayBookings(UUID showtimeId, Instant now);

	@Modifying
	@Query(nativeQuery = true, value = """
		update booking set status = 'CANCELLED'
		where showtime_id = :showtimeId and status = 'CONFIRMED' and payment_source = 'GATEWAY'
		""")
	void cancelConfirmedGatewayBookings(UUID showtimeId);

	@Modifying
	@Query(nativeQuery = true, value = """
		update booking set status = 'REFUNDED'
		where showtime_id = :showtimeId and status = 'CONFIRMED' and payment_source = 'LEGACY_SIMULATED'
		""")
	void refundConfirmedLegacyBookings(UUID showtimeId);

	@Modifying
	@Query(nativeQuery = true, value = """
		delete from booked_seat bs
		using booking b
		where bs.booking_id = b.id
		  and b.showtime_id = :showtimeId
		  and b.status in ('CANCELLED', 'REFUNDED')
		""")
	void releaseBookedSeatsForCancelledOrRefunded(UUID showtimeId);

	boolean existsByMovieId(UUID movieId);

	boolean existsByAuditoriumId(UUID auditoriumId);
}
