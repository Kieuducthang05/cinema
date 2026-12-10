package vn.edu.uet.cinema.persistence.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionOperations;
import vn.edu.uet.cinema.business.ConflictException;
import vn.edu.uet.cinema.business.booking.BookedSeat;
import vn.edu.uet.cinema.business.booking.Booking;
import vn.edu.uet.cinema.business.booking.BookingStatus;
import vn.edu.uet.cinema.business.booking.SeatsTakenException;

/**
 * A real deadlock between lapsed-Hold deletes depends on the order PostgreSQL visits rows, so it can't be forced
 * reliably against the database; the retry is checked here with the deadlock thrown by a mock.
 */
class JpaBookingRepositoryTest {

	private static final Instant NOW = Instant.parse("2026-10-01T10:00:00Z");

	private final BookingEntityRepository jpa = mock(BookingEntityRepository.class);
	private final JpaBookingRepository repository = new JpaBookingRepository(jpa,
		TransactionOperations.withoutTransaction(), Clock.fixed(NOW, ZoneOffset.UTC), mock(vn.edu.uet.cinema.persistence.security.HoldSecurity.class));
	private final Booking booking = new Booking(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
		BookingStatus.PENDING, NOW, NOW.plusSeconds(600), List.of(new BookedSeat(UUID.randomUUID(), 100_000)));

	@Test
	void bookingThatLosesADeadlockIsRetriedOnce() {
		when(jpa.saveAndFlush(any())).thenThrow(new CannotAcquireLockException("deadlock detected"))
			.thenAnswer(invocation -> invocation.getArgument(0));

		assertThat(repository.saveNew(booking, NOW)).isEqualTo(booking);
		verify(jpa, times(2)).saveAndFlush(any());
	}

	@Test
	void secondDeadlockIsAConflictThatDoesNotClaimTheSeatsAreTaken() {
		when(jpa.saveAndFlush(any())).thenThrow(new CannotAcquireLockException("deadlock detected"));

		assertThatThrownBy(() -> repository.saveNew(booking, NOW)).isInstanceOf(ConflictException.class)
			.isNotInstanceOf(SeatsTakenException.class);
		verify(jpa, times(2)).saveAndFlush(any());
	}

	@Test
	void conflictQueriesOnlyRequestedSeatsAndKeepsRequestOrder() {
		UUID a = UUID.randomUUID();
		UUID free = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		List<UUID> requested = List.of(a, free, b);
		Booking attempt = new Booking(UUID.randomUUID(), booking.customerId(), booking.showtimeId(),
			BookingStatus.PENDING, NOW, NOW.plusSeconds(600),
			requested.stream().map(id -> new BookedSeat(id, 100_000)).toList());
		when(jpa.saveAndFlush(any())).thenThrow(seatConflict());
		// Precheck sees free Seats; another transaction wins before our INSERT.
		when(jpa.findOccupiedSeatIds(attempt.showtimeId(), requested, NOW)).thenReturn(List.of(), List.of(b, a));

		assertThatThrownBy(() -> repository.saveNew(attempt, NOW)).isInstanceOfSatisfying(SeatsTakenException.class,
			error -> assertThat(error.seatIds()).containsExactly(a, b));
		verify(jpa, times(2)).findOccupiedSeatIds(attempt.showtimeId(), requested, NOW);
		verify(jpa, never()).findOccupiedSeats(any(), any());
	}

	@Test
	void conflictReadUsesCurrentTimeAndCanReportSeatsAlreadyReleased() {
		Instant readTime = NOW.plusSeconds(601);
		JpaBookingRepository delayed = new JpaBookingRepository(jpa, TransactionOperations.withoutTransaction(),
			Clock.fixed(readTime, ZoneOffset.UTC), mock(vn.edu.uet.cinema.persistence.security.HoldSecurity.class));
		List<UUID> requested = booking.seats().stream().map(BookedSeat::seatId).toList();
		when(jpa.saveAndFlush(any())).thenThrow(seatConflict());
		when(jpa.findOccupiedSeatIds(booking.showtimeId(), requested, readTime)).thenReturn(List.of());

		assertThatThrownBy(() -> delayed.saveNew(booking, NOW)).isInstanceOfSatisfying(SeatsTakenException.class,
			error -> assertThat(error.seatIds()).isEmpty());
		verify(jpa).findOccupiedSeatIds(booking.showtimeId(), requested, readTime);
		verify(jpa, never()).findOccupiedSeats(any(), any());
	}

	@Test
	void alreadyOccupiedSeatsAreReportedWithoutAttemptingAnInsert() {
		List<UUID> requested = booking.seats().stream().map(BookedSeat::seatId).toList();
		when(jpa.findOccupiedSeatIds(booking.showtimeId(), requested, NOW)).thenReturn(requested);

		assertThatThrownBy(() -> repository.saveNew(booking, NOW)).isInstanceOfSatisfying(SeatsTakenException.class,
			error -> assertThat(error.seatIds()).containsExactlyElementsOf(requested));
		verify(jpa, never()).saveAndFlush(any());
	}

	@Test
	void cancelledShowtimeTakesPrecedenceOverOccupiedSeats() {
		when(jpa.lockShowtimeStatus(booking.showtimeId())).thenReturn("CANCELLED");

		assertThatThrownBy(() -> repository.saveNew(booking, NOW)).isInstanceOf(ConflictException.class)
			.isNotInstanceOf(SeatsTakenException.class).hasMessage("Showtime is Cancelled");
		verify(jpa, never()).findOccupiedSeatIds(any(), any(), any());
		verify(jpa, never()).saveAndFlush(any());
	}

	private DataIntegrityViolationException seatConflict() {
		return new DataIntegrityViolationException("Seat conflict",
			new ConstraintViolationException("Duplicate seat", new SQLException("duplicate", "23505"),
				"uq_booked_seat_showtime_seat"));
	}
}
