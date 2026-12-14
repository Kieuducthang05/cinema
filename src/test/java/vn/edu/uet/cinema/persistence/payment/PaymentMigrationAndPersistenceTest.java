package vn.edu.uet.cinema.persistence.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.edu.uet.cinema.TestcontainersConfiguration;
import vn.edu.uet.cinema.business.account.AccountService;
import vn.edu.uet.cinema.business.auditorium.Auditorium;
import vn.edu.uet.cinema.business.auditorium.AuditoriumService;
import vn.edu.uet.cinema.business.booking.Booking;
import vn.edu.uet.cinema.business.booking.BookingRepository;
import vn.edu.uet.cinema.business.booking.BookingService;
import vn.edu.uet.cinema.business.booking.BookingStatus;
import vn.edu.uet.cinema.business.cinema.CinemaService;
import vn.edu.uet.cinema.business.movie.AgeRating;
import vn.edu.uet.cinema.business.movie.MovieService;
import vn.edu.uet.cinema.business.payment.PaymentAttempt;
import vn.edu.uet.cinema.business.payment.PaymentAttemptRepository;
import vn.edu.uet.cinema.business.payment.PaymentEvent;
import vn.edu.uet.cinema.business.payment.PaymentEventOutcome;
import vn.edu.uet.cinema.business.payment.PaymentEventRepository;
import vn.edu.uet.cinema.business.payment.PaymentStatus;
import vn.edu.uet.cinema.business.payment.RefundReason;
import vn.edu.uet.cinema.business.payment.RefundRequest;
import vn.edu.uet.cinema.business.payment.RefundRequestRepository;
import vn.edu.uet.cinema.business.payment.RefundStatus;
import vn.edu.uet.cinema.business.showtime.CancellationReason;
import vn.edu.uet.cinema.business.showtime.SeatOccupancyReader;
import vn.edu.uet.cinema.business.showtime.SeatStatus;
import vn.edu.uet.cinema.business.showtime.ShowtimeService;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PaymentMigrationAndPersistenceTest {

	@Autowired DataSource dataSource;
	@Autowired JdbcTemplate jdbc;
	@Autowired AccountService accounts;
	@Autowired CinemaService cinemas;
	@Autowired AuditoriumService auditoriums;
	@Autowired MovieService movies;
	@Autowired ShowtimeService showtimes;
	@Autowired BookingService bookings;
	@Autowired BookingRepository bookingRepository;
	@Autowired SeatOccupancyReader occupancy;
	@Autowired PaymentAttemptRepository paymentAttempts;
	@Autowired PaymentEventRepository paymentEvents;
	@Autowired RefundRequestRepository refundRequests;

	private final Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

	@Test
	void flywayPreservesBookingHistoryAndTreatsLegacyCreatedAttemptsAsUncertain() {
		String schema = "b2_upgrade_test";
		jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
		jdbc.execute("CREATE SCHEMA " + schema);
		try {
			Flyway phase1 = Flyway.configure()
				.dataSource(dataSource)
				.schemas(schema)
				.locations("classpath:db/migration")
				.target("9")
				.load();
			phase1.migrate();

			UUID accountId = UUID.randomUUID();
			UUID movieId = UUID.randomUUID();
			UUID cinemaId = UUID.randomUUID();
			UUID auditoriumId = UUID.randomUUID();
			UUID seat1 = UUID.randomUUID();
			UUID seat2 = UUID.randomUUID();
			UUID seat3 = UUID.randomUUID();
			UUID showtimeId = UUID.randomUUID();
			UUID pendingId = UUID.randomUUID();
			UUID confirmedId = UUID.randomUUID();
			UUID refundedId = UUID.randomUUID();

			jdbc.update("INSERT INTO " + schema + ".account (id, email, password_hash, full_name, role, created_at) "
				+ "VALUES (?, 'legacy@example.com', 'hash', 'Legacy User', 'CUSTOMER', ?)", accountId, Timestamp.from(now));
			jdbc.update("INSERT INTO " + schema + ".movie (id, title, description, duration_minutes, genre, age_rating, release_date, poster_url) "
				+ "VALUES (?, 'Legacy Movie', 'Desc', 90, 'Drama', 'P', DATE '2026-09-01', 'poster')", movieId);
			jdbc.update("INSERT INTO " + schema + ".cinema (id, name, address) VALUES (?, 'Legacy Cinema', 'Addr')", cinemaId);
			jdbc.update("INSERT INTO " + schema + ".auditorium (id, cinema_id, name, rows, seats_per_row) VALUES (?, ?, 'Hall', 1, 3)",
				auditoriumId, cinemaId);
			jdbc.update("INSERT INTO " + schema + ".seat (id, auditorium_id, row_letter, seat_number, type) VALUES (?, ?, 'A', 1, 'STANDARD')",
				seat1, auditoriumId);
			jdbc.update("INSERT INTO " + schema + ".seat (id, auditorium_id, row_letter, seat_number, type) VALUES (?, ?, 'A', 2, 'VIP')",
				seat2, auditoriumId);
			jdbc.update("INSERT INTO " + schema + ".seat (id, auditorium_id, row_letter, seat_number, type) VALUES (?, ?, 'A', 3, 'STANDARD')",
				seat3, auditoriumId);
			jdbc.update("INSERT INTO " + schema + ".showtime (id, movie_id, auditorium_id, starts_at, ends_at, base_price, status) "
				+ "VALUES (?, ?, ?, ?, ?, 100000, 'SCHEDULED')",
				showtimeId, movieId, auditoriumId, Timestamp.from(now.plus(1, ChronoUnit.DAYS)),
				Timestamp.from(now.plus(1, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS)));

			jdbc.update("INSERT INTO " + schema + ".booking (id, customer_id, showtime_id, status, created_at, expires_at) "
				+ "VALUES (?, ?, ?, 'PENDING', ?, ?)", pendingId, accountId, showtimeId, Timestamp.from(now), Timestamp.from(now.plusSeconds(600)));
			jdbc.update("INSERT INTO " + schema + ".booking (id, customer_id, showtime_id, status, created_at, expires_at) "
				+ "VALUES (?, ?, ?, 'CONFIRMED', ?, ?)", confirmedId, accountId, showtimeId, Timestamp.from(now), Timestamp.from(now.plusSeconds(600)));
			jdbc.update("INSERT INTO " + schema + ".booking (id, customer_id, showtime_id, status, created_at, expires_at) "
				+ "VALUES (?, ?, ?, 'REFUNDED', ?, ?)", refundedId, accountId, showtimeId, Timestamp.from(now), Timestamp.from(now.plusSeconds(600)));

			jdbc.update("INSERT INTO " + schema + ".booked_seat (booking_id, showtime_id, seat_id, price) VALUES (?, ?, ?, 100000)",
				pendingId, showtimeId, seat1);
			jdbc.update("INSERT INTO " + schema + ".booked_seat (booking_id, showtime_id, seat_id, price) VALUES (?, ?, ?, 120000)",
				confirmedId, showtimeId, seat2);
			jdbc.update("INSERT INTO " + schema + ".booked_seat (booking_id, showtime_id, seat_id, price) VALUES (?, ?, ?, 100000)",
				refundedId, showtimeId, seat3);

			Flyway v13 = Flyway.configure()
				.dataSource(dataSource)
				.schemas(schema)
				.locations("classpath:db/migration")
				.target("13")
				.load();
			v13.migrate();

			Integer itemCount = jdbc.queryForObject("SELECT count(*) FROM " + schema + ".booking_item", Integer.class);
			assertThat(itemCount).isEqualTo(3);

			Map<String, Object> pendingRow = jdbc.queryForMap(
				"SELECT status, payment_source FROM " + schema + ".booking WHERE id = ?", pendingId);
			Map<String, Object> confirmedRow = jdbc.queryForMap(
				"SELECT status, payment_source FROM " + schema + ".booking WHERE id = ?", confirmedId);
			Map<String, Object> refundedRow = jdbc.queryForMap(
				"SELECT status, payment_source FROM " + schema + ".booking WHERE id = ?", refundedId);

			assertThat(pendingRow.get("payment_source")).isEqualTo("GATEWAY");
			assertThat(confirmedRow.get("payment_source")).isEqualTo("LEGACY_SIMULATED");
			assertThat(refundedRow.get("payment_source")).isEqualTo("LEGACY_SIMULATED");

			Integer activeSeats = jdbc.queryForObject("SELECT count(*) FROM " + schema + ".booked_seat", Integer.class);
			assertThat(activeSeats).isEqualTo(2);
			Integer refundedSeatLeft = jdbc.queryForObject(
				"SELECT count(*) FROM " + schema + ".booked_seat WHERE booking_id = ?", Integer.class, refundedId);
			assertThat(refundedSeatLeft).isZero();
			UUID legacyAttempt = UUID.randomUUID();
			jdbc.update("INSERT INTO " + schema + ".payment_attempt "
				+ "(id, booking_id, provider, merchant_reference, status, amount, currency, created_at, updated_at) "
				+ "VALUES (?, ?, 'fake', 'legacy-ref', 'CREATED', 100000, 'VND', now(), now())",
				legacyAttempt, pendingId);
			Flyway.configure().dataSource(dataSource).schemas(schema).target("14").load().migrate();
			assertThat(jdbc.queryForMap("SELECT status, merchant_reference FROM " + schema + ".payment_attempt WHERE id = ?",
				legacyAttempt)).containsEntry("status", "UNKNOWN").containsEntry("merchant_reference", "legacy-ref");

			Flyway.configure().dataSource(dataSource).schemas(schema).target("15").load().migrate();
			assertThat(jdbc.queryForMap("SELECT status, merchant_reference, checkout_va, checkout_qr FROM "
				+ schema + ".payment_attempt WHERE id = ?", legacyAttempt))
				.containsEntry("status", "UNKNOWN").containsEntry("merchant_reference", "legacy-ref")
				.containsEntry("checkout_va", null).containsEntry("checkout_qr", null);

		} finally {
			jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
		}
	}

	@Test
	void showtimeCancellationCreatesRefundOnlyForGatewayConfirmedBookingsAndNotLegacySimulated() {
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);

		Booking legacyBooking = bookings.book(customer(), showtimeId, List.of(hall.seats().get(0).id()), now);
		bookings.pay(legacyBooking.customerId(), legacyBooking.id(), now);
		jdbc.update("UPDATE booking SET payment_source = 'LEGACY_SIMULATED' WHERE id = ?", legacyBooking.id());

		Booking gatewayBooking = bookings.book(customer(), showtimeId, List.of(hall.seats().get(1).id()), now);
		bookings.pay(gatewayBooking.customerId(), gatewayBooking.id(), now);
		PaymentAttempt succeededAttempt = paymentAttempts.save(new PaymentAttempt(
			UUID.randomUUID(), gatewayBooking.id(), "fake", "CIN-" + gatewayBooking.id(),
			"fake_ref_1", "fake_tx_1", PaymentStatus.SUCCEEDED, gatewayBooking.totalPrice(), "VND",
			"http://localhost:8080/fake-checkout/1", now.plusSeconds(600), now, null, null, now, now));

		showtimes.cancel(showtimeId, CancellationReason.EQUIPMENT_FAILURE, null, now);

		assertThat(bookingRepository.findById(legacyBooking.id())).get().satisfies(b -> {
			assertThat(b.status()).isEqualTo(BookingStatus.REFUNDED);
			assertThat(b.totalPrice()).isEqualTo(legacyBooking.totalPrice());
		});
		assertThat(bookingRepository.findById(gatewayBooking.id())).get().satisfies(b -> {
			assertThat(b.status()).isEqualTo(BookingStatus.CANCELLED);
			assertThat(b.totalPrice()).isEqualTo(gatewayBooking.totalPrice());
		});
		assertThat(occupancy.statuses(showtimeId, now)).isEmpty();

		assertThat(refundRequests.findByBookingId(legacyBooking.id())).isEmpty();
		assertThat(refundRequests.findByPaymentAttemptId(succeededAttempt.id())).get().satisfies(refund -> {
			assertThat(refund.bookingId()).isEqualTo(gatewayBooking.id());
			assertThat(refund.status()).isEqualTo(RefundStatus.REQUESTED);
			assertThat(refund.reason()).isEqualTo(RefundReason.SHOWTIME_CANCELLED);
			assertThat(refund.amount()).isEqualTo(gatewayBooking.totalPrice());
		});
	}

	@Test
	void expiringLapsedHoldWithPaymentAttemptPreservesBookingHistoryAndAttemptWhileFreeingSeat() {
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);
		UUID seatId = hall.seats().get(0).id();

		Booking lapsed = bookings.book(customer(), showtimeId, List.of(seatId), now.minus(11, ChronoUnit.MINUTES));
		PaymentAttempt attempt = paymentAttempts.save(new PaymentAttempt(
			UUID.randomUUID(), lapsed.id(), "fake", "CIN-LAPSED-" + lapsed.id(),
			"fake_ref_lapsed", null, PaymentStatus.PENDING, lapsed.totalPrice(), "VND",
			"http://localhost:8080/fake-checkout/lapsed", now.minus(1, ChronoUnit.MINUTES),
			null, null, null, now.minus(11, ChronoUnit.MINUTES), now.minus(11, ChronoUnit.MINUTES)));

		Booking replacement = bookings.book(customer(), showtimeId, List.of(seatId), now);

		assertThat(bookingRepository.findById(lapsed.id())).get().satisfies(b -> {
			assertThat(b.status()).isEqualTo(BookingStatus.EXPIRED);
			assertThat(b.seats()).isEqualTo(lapsed.seats());
		});
		assertThat(paymentAttempts.findById(attempt.id())).isPresent();
		assertThat(bookingRepository.findById(replacement.id())).get().extracting(Booking::status)
			.isEqualTo(BookingStatus.PENDING);
		assertThat(occupancy.statuses(showtimeId, now)).containsExactly(Map.entry(seatId, SeatStatus.HELD));
	}

	@Test
	void paymentRepositoriesEnforceDbUniqueConstraints() {
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);
		Booking booking = bookings.book(customer(), showtimeId, List.of(hall.seats().get(0).id()), now);

		PaymentAttempt firstAttempt = paymentAttempts.save(new PaymentAttempt(
			UUID.randomUUID(), booking.id(), "fake", "CIN-ATTEMPT-1-" + booking.id(),
			"fake_ref_a1", null, PaymentStatus.PENDING, booking.totalPrice(), "VND",
			"http://localhost:8080/fake-checkout/a1", now.plusSeconds(600), null, null, null, now, now));

		assertThat(paymentAttempts.findActiveByBookingId(booking.id())).contains(firstAttempt);
		assertThat(paymentAttempts.findByMerchantReference(firstAttempt.merchantReference())).contains(firstAttempt);

		// Partial unique index uq_payment_attempt_booking_active blocks a second active attempt.
		PaymentAttempt duplicateActive = new PaymentAttempt(
			UUID.randomUUID(), booking.id(), "fake", "CIN-ATTEMPT-2-" + booking.id(),
			"fake_ref_a2", null, PaymentStatus.CREATED, booking.totalPrice(), "VND",
			null, null, null, null, null, now, now);
		assertThatThrownBy(() -> paymentAttempts.save(duplicateActive)).isInstanceOf(DataIntegrityViolationException.class);

		// Once FAILED, opening a new attempt is allowed.
		paymentAttempts.save(new PaymentAttempt(
			firstAttempt.id(), firstAttempt.bookingId(), firstAttempt.provider(), firstAttempt.merchantReference(),
			firstAttempt.providerReference(), null, PaymentStatus.FAILED, firstAttempt.amount(), firstAttempt.currency(),
			firstAttempt.checkoutUrl(), firstAttempt.checkoutExpiresAt(), null, "FAKE_FAIL", "Failed",
			firstAttempt.createdAt(), now.plusSeconds(1)));

		PaymentAttempt secondAttempt = paymentAttempts.save(new PaymentAttempt(
			UUID.randomUUID(), booking.id(), "fake", "CIN-ATTEMPT-2-" + booking.id(),
			"fake_ref_a2", null, PaymentStatus.CREATED, booking.totalPrice(), "VND",
			null, null, null, null, null, now.plusSeconds(2), now.plusSeconds(2)));
		assertThat(paymentAttempts.findLatestByBookingId(booking.id())).contains(secondAttempt);

		// payment_event deduplicates by (provider, event_id)
		PaymentEvent event = new PaymentEvent(
			UUID.randomUUID(), "fake", "evt-" + booking.id(), secondAttempt.id(),
			secondAttempt.merchantReference(), "fake_tx_2", PaymentStatus.SUCCEEDED,
			PaymentEventOutcome.APPLIED, "{\"eventId\":\"evt\"}", now, now);
		assertThat(paymentEvents.insertIfAbsent(event)).isTrue();
		assertThat(paymentEvents.insertIfAbsent(new PaymentEvent(
			UUID.randomUUID(), "fake", event.eventId(), secondAttempt.id(),
			secondAttempt.merchantReference(), "fake_tx_2", PaymentStatus.SUCCEEDED,
			PaymentEventOutcome.IGNORED_DUPLICATE, "{\"eventId\":\"evt\"}", now, now))).isFalse();
		assertThat(paymentEvents.findByProviderAndEventId("fake", event.eventId())).isPresent();

		// refund_request enforces unique payment_attempt_id
		RefundRequest refund = refundRequests.save(new RefundRequest(
			UUID.randomUUID(), booking.id(), secondAttempt.id(), "fake", "refund-" + secondAttempt.id(),
			null, booking.totalPrice(), "VND", RefundReason.LATE_PAYMENT, RefundStatus.REQUESTED,
			0, now, null, null, null, now, now));
		assertThat(refundRequests.findById(refund.id())).contains(refund);
		assertThatThrownBy(() -> refundRequests.save(new RefundRequest(
			UUID.randomUUID(), booking.id(), secondAttempt.id(), "fake", "refund-other-" + secondAttempt.id(),
			null, booking.totalPrice(), "VND", RefundReason.LATE_PAYMENT, RefundStatus.REQUESTED,
			0, now, null, null, null, now, now)))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	private UUID customer() {
		return accounts.registerCustomer("b2-" + UUID.randomUUID() + "@example.com", "password123", "Customer").id();
	}

	private Auditorium auditorium() {
		UUID cinemaId = cinemas.create("Cinema " + UUID.randomUUID(), "Address").id();
		return auditoriums.create(cinemaId, "Hall", 2, 2, List.of("B"), List.of());
	}

	private UUID showtime(Auditorium hall) {
		UUID movieId = movies.create("Film", "Synopsis", 90, "Drama", AgeRating.P,
			LocalDate.parse("2026-09-01"), "poster").id();
		return showtimes.create(movieId, hall.id(), now.plus(1, ChronoUnit.DAYS), 100_000).id();
	}
}
