package vn.edu.uet.cinema.persistence.booking;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.uet.cinema.TestcontainersConfiguration;
import vn.edu.uet.cinema.business.account.AccountService;
import vn.edu.uet.cinema.business.auditorium.Auditorium;
import vn.edu.uet.cinema.business.auditorium.AuditoriumService;
import vn.edu.uet.cinema.business.booking.*;
import vn.edu.uet.cinema.business.cinema.CinemaService;
import vn.edu.uet.cinema.business.movie.AgeRating;
import vn.edu.uet.cinema.business.movie.MovieService;
import vn.edu.uet.cinema.business.showtime.*;

/** PostgreSQL checks for complete statement snapshots and participation in an existing write transaction. */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import(TestcontainersConfiguration.class)
class BookingReadPersistenceTest {

	@Autowired BookingRepository repository;
	@Autowired BookingService bookings;
	@Autowired ShowtimeRepository showtimeRows;
	@Autowired ShowtimeService showtimes;
	@Autowired AccountService accounts;
	@Autowired AuditoriumService auditoriums;
	@Autowired CinemaService cinemas;
	@Autowired MovieService movies;
	@Autowired EntityManagerFactory entityManagerFactory;
	@Autowired PlatformTransactionManager transactions;
	private final Instant now = Instant.now();

	@Test
	void bookingReadIsOneSnapshotWithEverySeatAndNoSurroundingTransaction() {
		Booking saved = hold(customer(), now);
		Statistics statistics = cleared();

		Booking found = repository.findById(saved.id()).orElseThrow();

		assertThat(found.id()).isEqualTo(saved.id());
		assertThat(found.status()).isEqualTo(BookingStatus.PENDING);
		assertThat(found.seats()).containsExactlyInAnyOrderElementsOf(saved.seats());
		assertThat(found.totalPrice()).isEqualTo(saved.totalPrice());
		oneStatementWithoutTransaction(statistics);
	}

	@Test
	void customerListFetchesAllSeatsOnceAndKeepsNewestFirst() {
		UUID customer = customer();
		Booking first = hold(customer, now);
		bookings.pay(customer, first.id(), now);
		Booking latest = hold(customer, now.plusSeconds(1));
		Statistics statistics = cleared();

		List<Booking> found = repository.findByCustomer(customer);

		assertThat(found).extracting(Booking::id).containsExactly(latest.id(), first.id());
		assertThat(found.get(0).seats()).containsExactlyInAnyOrderElementsOf(latest.seats());
		assertThat(found.get(1).seats()).containsExactlyInAnyOrderElementsOf(first.seats());
		assertThat(found.get(1).status()).isEqualTo(BookingStatus.CONFIRMED);
		oneStatementWithoutTransaction(statistics);
	}

	@Test
	void pendingGuardSelectsOnlyIdAndExcludesTheExactExpiryBoundary() {
		Booking saved = hold(customer(), now);
		Statistics statistics = cleared();

		assertThat(repository.findLivePendingId(saved.customerId(), saved.expiresAt().minusNanos(1_000)))
			.contains(saved.id());
		oneStatementWithoutTransaction(statistics);
		assertThat(statistics.getEntityLoadCount()).isZero();
		assertThat(statistics.getCollectionFetchCount()).isZero();
		statistics.clear();
		assertThat(repository.findLivePendingId(saved.customerId(), saved.expiresAt())).isEmpty();
		oneStatementWithoutTransaction(statistics);
	}

	@Test
	void fullPendingReadIsCompleteAndBecomesEmptyAfterConfirmation() {
		Booking saved = hold(customer(), now);
		Statistics statistics = cleared();

		Booking pending = repository.findLivePending(saved.customerId(), now).orElseThrow();
		assertThat(pending.seats()).containsExactlyInAnyOrderElementsOf(saved.seats());
		oneStatementWithoutTransaction(statistics);
		assertThat(repository.confirm(saved.id(), now)).isTrue();
		statistics.clear();
		assertThat(repository.findLivePending(saved.customerId(), now)).isEmpty();
		oneStatementWithoutTransaction(statistics);
	}

	@Test
	void singleShowtimeReadIsFreshAfterCancellation() {
		Booking saved = hold(customer(), now);
		Statistics statistics = cleared();

		assertThat(showtimeRows.findById(saved.showtimeId()).orElseThrow().status())
			.isEqualTo(ShowtimeStatus.SCHEDULED);
		oneStatementWithoutTransaction(statistics);
		showtimes.cancel(saved.showtimeId(), CancellationReason.EMERGENCY, null, now);
		statistics.clear();
		assertThat(showtimeRows.findById(saved.showtimeId()).orElseThrow().status())
			.isEqualTo(ShowtimeStatus.CANCELLED);
		oneStatementWithoutTransaction(statistics);
		assertThat(repository.findById(saved.id()).orElseThrow().status()).isEqualTo(BookingStatus.CANCELLED);
	}

	@Test
	void readParticipatesInCallerTransactionAndDoesNotEscapeItsRollback() {
		Booking saved = hold(customer(), now);

		new TransactionTemplate(transactions).executeWithoutResult(tx -> {
			assertThat(repository.confirm(saved.id(), now)).isTrue();
			assertThat(repository.findById(saved.id()).orElseThrow().status()).isEqualTo(BookingStatus.CONFIRMED);
			tx.setRollbackOnly();
		});

		assertThat(repository.findById(saved.id()).orElseThrow().status()).isEqualTo(BookingStatus.PENDING);
		assertThat(repository.findById(saved.id()).orElseThrow().seats())
			.containsExactlyInAnyOrderElementsOf(saved.seats());
	}

	private Statistics cleared() {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.clear();
		return statistics;
	}

	private void oneStatementWithoutTransaction(Statistics statistics) {
		assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
		assertThat(statistics.getTransactionCount()).isZero();
	}

	private UUID customer() {
		return accounts.registerCustomer("f3-" + UUID.randomUUID() + "@example.com", "password123", "Customer").id();
	}

	private Booking hold(UUID customer, Instant at) {
		UUID cinema = cinemas.create("F3 " + UUID.randomUUID(), "Address").id();
		Auditorium hall = auditoriums.create(cinema, "Hall", 2, 2, List.of(), List.of());
		UUID movie = movies.create("Film", "Synopsis", 90, "Drama", AgeRating.P, LocalDate.parse("2026-09-01"), "poster").id();
		UUID showtime = showtimes.create(movie, hall.id(), now.plusSeconds(86_400), 100_000).id();
		return bookings.book(customer, showtime, List.of(hall.seats().get(0).id(), hall.seats().get(1).id()), at);
	}
}
