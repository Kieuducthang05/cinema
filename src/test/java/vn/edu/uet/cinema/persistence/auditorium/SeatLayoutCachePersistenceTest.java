package vn.edu.uet.cinema.persistence.auditorium;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.uet.cinema.TestcontainersConfiguration;
import vn.edu.uet.cinema.business.ConflictException;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.account.AccountService;
import vn.edu.uet.cinema.business.auditorium.*;
import vn.edu.uet.cinema.business.booking.BookingService;
import vn.edu.uet.cinema.business.cinema.CinemaService;
import vn.edu.uet.cinema.business.movie.AgeRating;
import vn.edu.uet.cinema.business.movie.MovieService;
import vn.edu.uet.cinema.business.showtime.*;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import(TestcontainersConfiguration.class)
class SeatLayoutCachePersistenceTest {

	@Autowired SeatLayoutReader layouts;
	@Autowired AuditoriumRepository repository;
	@Autowired AuditoriumService auditoriums;
	@Autowired CinemaService cinemas;
	@Autowired MovieService movies;
	@Autowired ShowtimeService showtimes;
	@Autowired BookingService bookings;
	@Autowired AccountService accounts;
	@Autowired EntityManagerFactory entityManagerFactory;
	@Autowired PlatformTransactionManager transactions;

	@Test
	void coldAndHotHaveIdenticalOrderedValuesAndHotExecutesNoLayoutSql() {
		Auditorium hall = hall();
		var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.clear();
		List<Seat> cold = layouts.seats(hall.id());
		assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
		assertThat(cold).extracting(Seat::label).containsExactly("A1", "A2", "B1", "B2", "C1", "C2");
		assertThat(cold).extracting(Seat::type).containsExactly(SeatType.STANDARD, SeatType.STANDARD,
			SeatType.VIP, SeatType.VIP, SeatType.COUPLE, SeatType.COUPLE);
		statistics.clear();
		assertThat(layouts.seats(hall.id())).isEqualTo(cold);
		assertThat(statistics.getPrepareStatementCount()).isZero();
	}

	@Test
	void changedLayoutIsVisibleOnlyAfterSuccessfulCommit() {
		Auditorium hall = hall();
		List<Seat> before = layouts.seats(hall.id());
		Auditorium changed = changed(hall);
		new TransactionTemplate(transactions).executeWithoutResult(tx -> {
			repository.save(changed);
			assertThat(layouts.seats(hall.id())).isEqualTo(changed.seats());
			assertThat(outsideTransaction(hall.id())).isSameAs(before);
		});
		assertThat(layouts.seats(hall.id())).isEqualTo(changed.seats());
	}

	@Test
	void rolledBackChangeKeepsWarmCacheAndNeverPublishesTransactionLocalData() {
		Auditorium hall = hall();
		List<Seat> before = layouts.seats(hall.id());
		new TransactionTemplate(transactions).executeWithoutResult(tx -> {
			repository.save(changed(hall));
			assertThat(layouts.seats(hall.id())).isEqualTo(changed(hall).seats());
			assertThat(outsideTransaction(hall.id())).isSameAs(before);
			tx.setRollbackOnly();
		});
		assertThat(layouts.seats(hall.id())).isSameAs(before);
		assertThat(repository.findById(hall.id()).orElseThrow().seats()).isEqualTo(before);
	}

	@Test
	void coldReadInsideRolledBackTransactionDoesNotPoisonSharedCache() {
		Auditorium hall = hall();
		new TransactionTemplate(transactions).executeWithoutResult(tx -> {
			repository.save(changed(hall));
			assertThat(layouts.seats(hall.id())).isEqualTo(changed(hall).seats());
			tx.setRollbackOnly();
		});
		assertThat(layouts.seats(hall.id())).isEqualTo(hall.seats());
	}

	@Test
	void committedDeleteInvalidatesButRolledBackDeletePreservesCachedRoom() {
		Auditorium hall = hall();
		List<Seat> before = layouts.seats(hall.id());
		new TransactionTemplate(transactions).executeWithoutResult(tx -> {
			repository.deleteById(hall.id());
			assertThatThrownBy(() -> layouts.seats(hall.id())).isInstanceOf(NotFoundException.class);
			assertThat(outsideTransaction(hall.id())).isSameAs(before);
			tx.setRollbackOnly();
		});
		assertThat(layouts.seats(hall.id())).isSameAs(before);
		auditoriums.delete(hall.id());
		assertThatThrownBy(() -> layouts.seats(hall.id())).isInstanceOf(NotFoundException.class);
	}

	@Test
	void failedWriteAndForeignKeyDeleteDoNotEvictCommittedLayout() {
		Auditorium hall = hall();
		List<Seat> before = layouts.seats(hall.id());
		Auditorium other = auditoriums.create(hall.cinemaId(), "Other", 1, 1, List.of(), List.of());
		assertThatThrownBy(() -> repository.save(new Auditorium(hall.id(), hall.cinemaId(), other.name(),
			hall.rows(), hall.seatsPerRow(), hall.seats()))).isInstanceOf(AuditoriumNameTakenException.class);
		assertThat(layouts.seats(hall.id())).isSameAs(before);
		showtime(hall, Instant.now().plusSeconds(86_400), 100_000);
		assertThatThrownBy(() -> repository.deleteById(hall.id())).isInstanceOf(ConflictException.class);
		assertThat(layouts.seats(hall.id())).isSameAs(before);
	}

	@Test
	void warmCacheKeepsPricesPerShowtimeAndOccupancyFreshAtExactHoldExpiry() {
		Auditorium hall = hall();
		Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
		Showtime first = showtime(hall, now.plusSeconds(86_400), 100_000);
		Showtime second = showtimes.create(first.movieId(), hall.id(), first.endsAt(), 150_000);
		List<SeatMapEntry> cold = showtimes.seatMap(first.id(), now);
		assertThat(showtimes.seatMap(first.id(), now)).isEqualTo(cold);
		assertThat(cold).extracting(entry -> entry.seat().price())
			.containsExactly(100_000L, 100_000L, 120_000L, 120_000L, 210_000L, 210_000L);
		assertThat(showtimes.seatMap(second.id(), now)).extracting(entry -> entry.seat().price())
			.containsExactly(150_000L, 150_000L, 170_000L, 170_000L, 310_000L, 310_000L);
		UUID customer = customer();
		var hold = bookings.book(customer, first.id(), List.of(hall.seats().getFirst().id()), now);
		assertThat(status(first, now)).isEqualTo(SeatStatus.HELD);
		assertThat(status(second, now)).isEqualTo(SeatStatus.AVAILABLE);
		// PostgreSQL timestamps have microsecond precision.
		assertThat(status(first, hold.expiresAt().minusNanos(1_000))).isEqualTo(SeatStatus.HELD);
		assertThat(status(first, hold.expiresAt())).isEqualTo(SeatStatus.AVAILABLE);
		bookings.abandon(customer, hold.id());
		assertThat(status(first, now)).isEqualTo(SeatStatus.AVAILABLE);
		var sold = bookings.book(customer, second.id(), List.of(hall.seats().getFirst().id()), now);
		assertThat(sold.seats().getFirst().price()).isEqualTo(150_000);
		bookings.pay(customer, sold.id(), now.plusSeconds(1));
		assertThat(status(second, now.plusSeconds(1))).isEqualTo(SeatStatus.SOLD);
		assertThat(status(first, now.plusSeconds(1))).isEqualTo(SeatStatus.AVAILABLE);
	}

	@Test
	void cancelledAndMissingShowtimesStillFailAfterCacheWarmup() {
		Auditorium hall = hall();
		Instant now = Instant.now();
		Showtime showtime = showtime(hall, now.plusSeconds(86_400), 100_000);
		showtimes.seatMap(showtime.id(), now);
		showtimes.cancel(showtime.id(), CancellationReason.EQUIPMENT_FAILURE, null, now);
		assertThatThrownBy(() -> showtimes.seatMap(showtime.id(), now)).isInstanceOf(ConflictException.class);
		assertThatThrownBy(() -> showtimes.seatMap(UUID.randomUUID(), now)).isInstanceOf(NotFoundException.class);
	}

	private List<Seat> outsideTransaction(UUID id) {
		try (var worker = Executors.newSingleThreadExecutor()) {
			return worker.submit(() -> layouts.seats(id)).get(5, TimeUnit.SECONDS);
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	private SeatStatus status(Showtime showtime, Instant now) {
		return showtimes.seatMap(showtime.id(), now).getFirst().status();
	}

	private Auditorium hall() {
		UUID cinema = cinemas.create("Cinema " + UUID.randomUUID(), "Address").id();
		return auditoriums.create(cinema, "Hall", 3, 2, List.of("B"), List.of("C"));
	}

	private Auditorium changed(Auditorium hall) {
		return new Auditorium(hall.id(), hall.cinemaId(), hall.name(), hall.rows(), hall.seatsPerRow(),
			hall.seats().stream().map(seat -> new Seat(seat.id(), seat.row(), seat.number(), SeatType.VIP)).toList());
	}

	private Showtime showtime(Auditorium hall, Instant start, long price) {
		UUID movie = movies.create("Film", "Synopsis", 90, "Drama", AgeRating.P,
			LocalDate.parse("2026-09-01"), "poster").id();
		return showtimes.create(movie, hall.id(), start, price);
	}

	private UUID customer() {
		return accounts.registerCustomer(UUID.randomUUID() + "@example.com", "password123", "Customer").id();
	}
}
