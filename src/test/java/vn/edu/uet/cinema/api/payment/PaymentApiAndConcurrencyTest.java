package vn.edu.uet.cinema.api.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.edu.uet.cinema.TestcontainersConfiguration;
import vn.edu.uet.cinema.business.auditorium.Auditorium;
import vn.edu.uet.cinema.business.auditorium.AuditoriumService;
import vn.edu.uet.cinema.business.booking.Booking;
import vn.edu.uet.cinema.business.booking.BookingService;
import vn.edu.uet.cinema.business.cinema.CinemaService;
import vn.edu.uet.cinema.business.movie.AgeRating;
import vn.edu.uet.cinema.business.movie.MovieService;
import vn.edu.uet.cinema.business.payment.PaymentAttempt;
import vn.edu.uet.cinema.business.payment.PaymentAttemptRepository;
import vn.edu.uet.cinema.business.payment.PaymentService;
import vn.edu.uet.cinema.business.payment.PaymentStatus;
import vn.edu.uet.cinema.business.payment.PaymentTransactionPort;
import vn.edu.uet.cinema.business.showtime.ShowtimeService;
import vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter;
import vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter.CheckoutBehavior;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PaymentApiAndConcurrencyTest {

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired MovieService movies;
	@Autowired CinemaService cinemas;
	@Autowired AuditoriumService auditoriums;
	@Autowired ShowtimeService showtimes;
	@Autowired BookingService bookings;
	@Autowired PaymentService paymentService;
	@Autowired PaymentTransactionPort transactions;
	@Autowired PaymentAttemptRepository paymentAttempts;
	@Autowired FakePaymentAdapter fakePaymentAdapter;

	@BeforeEach
	void resetFakeGateway() {
		fakePaymentAdapter.reset();
	}

	@Test
	void bt03ConcurrentAndRepeatedCheckoutCreateExactlyOneAttemptAndProtectOwnership() throws Exception {
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);
		String ownerToken = customer();
		String otherToken = customer();
		UUID seatId = hall.seats().get(0).id();

		String bookingBody = mvc.perform(post("/api/bookings")
				.header("Authorization", "Bearer " + ownerToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"showtimeId\":\"%s\",\"seatIds\":[\"%s\"]}".formatted(showtimeId, seatId)))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		String bookingId = JsonPath.read(bookingBody, "$.id");

		// GET before any attempt returns 404 with PAYMENT_NOT_FOUND
		mvc.perform(get("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + ownerToken))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));

		// Another customer cannot access POST or GET (returns 404 without revealing existence)
		mvc.perform(post("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + otherToken))
			.andExpect(status().isNotFound());
		mvc.perform(get("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + otherToken))
			.andExpect(status().isNotFound());

		// Concurrent POST /api/bookings/{id}/payment -> exactly one attempt created (one 201, one 200)
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		Callable<MvcResult> call = () -> {
			ready.countDown();
			start.await();
			return mvc.perform(post("/api/bookings/" + bookingId + "/payment")
					.header("Authorization", "Bearer " + ownerToken))
				.andReturn();
		};
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<MvcResult> f1 = pool.submit(call);
			Future<MvcResult> f2 = pool.submit(call);
			ready.await();
			start.countDown();
			MvcResult r1 = f1.get();
			MvcResult r2 = f2.get();

			List<Integer> statuses = List.of(r1.getResponse().getStatus(), r2.getResponse().getStatus());
			assertThat(statuses).containsExactlyInAnyOrder(201, 200);

			String attemptId1 = JsonPath.read(r1.getResponse().getContentAsString(), "$.attemptId");
			String attemptId2 = JsonPath.read(r2.getResponse().getContentAsString(), "$.attemptId");
			String ref1 = JsonPath.read(r1.getResponse().getContentAsString(), "$.merchantReference");
			String ref2 = JsonPath.read(r2.getResponse().getContentAsString(), "$.merchantReference");
			assertThat(attemptId1).isEqualTo(attemptId2);
			assertThat(ref1).isEqualTo(ref2);
		} finally {
			pool.shutdownNow();
		}

		Integer attemptCount = jdbc.queryForObject(
			"SELECT count(*) FROM payment_attempt WHERE booking_id = ?", Integer.class, UUID.fromString(bookingId));
		assertThat(attemptCount).isEqualTo(1);

		// Sequential GET returns the same authoritative state
		mvc.perform(get("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + ownerToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.bookingId").value(bookingId))
			.andExpect(jsonPath("$.bookingStatus").value("PENDING"))
			.andExpect(jsonPath("$.paymentStatus").value("PENDING"))
			.andExpect(jsonPath("$.amount").value(100_000))
			.andExpect(jsonPath("$.currency").value("VND"))
			.andExpect(jsonPath("$.checkoutUrl").isNotEmpty());
	}

	@Test
	void bt03GetRemainsReadableAfterHoldExpiryWhileNewCheckoutIsRejected() throws Exception {
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);
		String token = customer();
		UUID customerId = UUID.fromString(JsonPath.read(mvc.perform(get("/api/me")
			.header("Authorization", "Bearer " + token)).andReturn().getResponse().getContentAsString(), "$.id"));

		Instant elevenMinutesAgo = Instant.now().minus(11, ChronoUnit.MINUTES);
		Booking lapsedWithoutAttempt = bookings.book(customerId, showtimeId, List.of(hall.seats().get(0).id()),
			elevenMinutesAgo);

		// Expired hold with no attempt cannot start a new payment (409)
		mvc.perform(post("/api/bookings/" + lapsedWithoutAttempt.id() + "/payment")
				.header("Authorization", "Bearer " + token))
			.andExpect(status().isConflict());

		// Expired hold that already has an attempt remains readable via GET
		paymentAttempts.save(new PaymentAttempt(
			UUID.randomUUID(), lapsedWithoutAttempt.id(), "fake", "CIN-EXPIRED-" + lapsedWithoutAttempt.id(),
			"fake_ref_exp", null, PaymentStatus.PENDING, lapsedWithoutAttempt.totalPrice(), "VND",
			"http://localhost:8080/fake-checkout/exp", elevenMinutesAgo.plus(10, ChronoUnit.MINUTES),
			null, null, null, elevenMinutesAgo, elevenMinutesAgo));

		mvc.perform(get("/api/bookings/" + lapsedWithoutAttempt.id() + "/payment")
				.header("Authorization", "Bearer " + token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.bookingStatus").value("EXPIRED"))
			.andExpect(jsonPath("$.paymentStatus").value("PENDING"));
	}

	@Test
	void bt04CheckoutTimeoutTransitionsToUnknownAndRetriesReuseSameReference() throws Exception {
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);
		String token = customer();
		String bookingBody = mvc.perform(post("/api/bookings")
				.header("Authorization", "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"showtimeId\":\"%s\",\"seatIds\":[\"%s\"]}".formatted(showtimeId, hall.seats().get(0).id())))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		String bookingId = JsonPath.read(bookingBody, "$.id");

		// Simulate provider accepting request but response timing out
		fakePaymentAdapter.setNextCheckoutBehavior(CheckoutBehavior.TIMEOUT_AFTER_PROVIDER_ACCEPTED);

		String firstResponse = mvc.perform(post("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + token))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.paymentStatus").value("UNKNOWN"))
			.andExpect(jsonPath("$.merchantReference").isNotEmpty())
			.andReturn().getResponse().getContentAsString();

		String attemptId = JsonPath.read(firstResponse, "$.attemptId");
		String merchantReference = JsonPath.read(firstResponse, "$.merchantReference");

		// Retrying POST reuses the same attempt & queries provider instead of opening a second attempt
		mvc.perform(post("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.attemptId").value(attemptId))
			.andExpect(jsonPath("$.merchantReference").value(merchantReference))
			.andExpect(jsonPath("$.checkoutUrl").isNotEmpty())
			.andExpect(jsonPath("$.paymentStatus").value("PENDING"));
		assertThat(fakePaymentAdapter.createdPaymentCount()).isOne();

		Integer attemptCount = jdbc.queryForObject(
			"SELECT count(*) FROM payment_attempt WHERE booking_id = ?", Integer.class, UUID.fromString(bookingId));
		assertThat(attemptCount).isEqualTo(1);

		// Also verify reconcileAttempt recovers an UNKNOWN attempt directly
		fakePaymentAdapter.simulateProviderPaymentStatus(merchantReference, PaymentStatus.EXPIRED, null);
		PaymentAttempt reconciled = paymentService.reconcileAttempt(UUID.fromString(attemptId), Instant.now());
		assertThat(reconciled.status()).isEqualTo(PaymentStatus.EXPIRED);
	}

	@Test
	void concurrentRetriesResumeCommittedCheckoutWithOneProviderSession() throws Exception {
		String token = customer();
		PaymentAttempt prepared = prepareWithoutDispatch(token);
		var start = new CyclicBarrier(2);
		Callable<String> retry = () -> {
			start.await(5, TimeUnit.SECONDS);
			String body = mvc.perform(post("/api/bookings/" + prepared.bookingId() + "/payment")
					.header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.attemptId").value(prepared.id().toString()))
				.andExpect(jsonPath("$.merchantReference").value(prepared.merchantReference()))
				.andReturn().getResponse().getContentAsString();
			return JsonPath.read(body, "$.paymentStatus");
		};
		try (var pool = Executors.newFixedThreadPool(2)) {
			var first = pool.submit(retry);
			var second = pool.submit(retry);
			assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
				.contains("PENDING").doesNotContain("FAILED");
		}
		mvc.perform(get("/api/bookings/" + prepared.bookingId() + "/payment")
				.header("Authorization", "Bearer " + token))
			.andExpect(jsonPath("$.checkoutUrl").isNotEmpty())
			.andExpect(jsonPath("$.paymentStatus").value("PENDING"));
		assertThat(fakePaymentAdapter.createdPaymentCount()).isOne();
		assertThat(jdbc.queryForObject("select count(*) from payment_attempt where booking_id = ?",
			Integer.class, prepared.bookingId())).isOne();
	}

	@Test
	void workerResumesAnUnsentCheckoutAndSkipsAnExpiredHold() throws Exception {
		PaymentAttempt live = prepareWithoutDispatch(customer());
		PaymentAttempt expired = prepareWithoutDispatch(customer());
		Instant now = Instant.now();
		PaymentAttempt skipped = paymentService.reconcileAttempt(expired.id(), now.plus(11, ChronoUnit.MINUTES));
		assertThat(skipped.status()).isEqualTo(PaymentStatus.EXPIRED);
		assertThat(fakePaymentAdapter.createdPaymentCount()).isZero();

		paymentService.reconcileStaleAttempts(now, 50, () -> now);
		PaymentAttempt recovered = transactions.findAttemptById(live.id()).orElseThrow();
		assertThat(recovered.status()).isEqualTo(PaymentStatus.PENDING);
		assertThat(recovered.checkoutUrl()).isNotBlank();
		assertThat(recovered.merchantReference()).isEqualTo(live.merchantReference());
		assertThat(fakePaymentAdapter.queryPayment(live.merchantReference(), null).providerReference())
			.isEqualTo(recovered.providerReference());
	}

	@Test
	void retryAfterDispatchClaimAndBeforeHttpReusesTheCommittedReference() throws Exception {
		String token = customer();
		PaymentAttempt prepared = prepareWithoutDispatch(token);
		assertThat(transactions.prepareCheckoutDispatch(prepared, false, Instant.now())).isPresent();
		assertThat(fakePaymentAdapter.createdPaymentCount()).isZero();

		mvc.perform(post("/api/bookings/" + prepared.bookingId() + "/payment").header("Authorization", "Bearer " + token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.attemptId").value(prepared.id().toString()))
			.andExpect(jsonPath("$.merchantReference").value(prepared.merchantReference()))
			.andExpect(jsonPath("$.paymentStatus").value("PENDING"))
			.andExpect(jsonPath("$.checkoutUrl").isNotEmpty());
		assertThat(fakePaymentAdapter.createdPaymentCount()).isOne();
	}

	@Test
	void aRetryDoesNotReopenAnAbandonedBookingAfterUncertainDispatch() throws Exception {
		String token = customer();
		PaymentAttempt prepared = prepareWithoutDispatch(token);
		assertThat(transactions.prepareCheckoutDispatch(prepared, false, Instant.now())).isPresent();
		mvc.perform(delete("/api/bookings/" + prepared.bookingId())
				.header("Authorization", "Bearer " + token))
			.andExpect(status().isNoContent());

		mvc.perform(post("/api/bookings/" + prepared.bookingId() + "/payment").header("Authorization", "Bearer " + token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.attemptId").value(prepared.id().toString()))
			.andExpect(jsonPath("$.bookingStatus").value("CANCELLED"))
			.andExpect(jsonPath("$.paymentStatus").value("UNKNOWN"));
		assertThat(fakePaymentAdapter.createdPaymentCount()).isZero();
	}

	private PaymentAttempt prepareWithoutDispatch(String token) throws Exception {
		UUID customerId = UUID.fromString(JsonPath.read(mvc.perform(get("/api/me")
			.header("Authorization", "Bearer " + token)).andReturn().getResponse().getContentAsString(), "$.id"));
		Auditorium hall = auditorium();
		Instant now = Instant.now();
		Booking booking = bookings.book(customerId, showtime(hall), List.of(hall.seats().getFirst().id()), now);
		// Stop at the durable boundary before any provider request.
		return transactions.prepareAttempt(customerId, booking.id(), fakePaymentAdapter.providerCode(), now).attempt();
	}

	private Auditorium auditorium() {
		UUID cinemaId = cinemas.create("Cinema " + UUID.randomUUID(), "Address").id();
		return auditoriums.create(cinemaId, "Hall", 2, 2, List.of("B"), List.of());
	}

	private UUID showtime(Auditorium hall) {
		UUID movieId = movies.create("Film", "Synopsis", 90, "Drama", AgeRating.P, LocalDate.parse("2026-09-01"),
			"poster").id();
		return showtimes.create(movieId, hall.id(), Instant.now().plus(1, ChronoUnit.DAYS), 100_000).id();
	}

	private String customer() throws Exception {
		String email = "pay-" + UUID.randomUUID() + "@example.com";
		mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"%s\",\"password\":\"password123\",\"fullName\":\"Customer\"}".formatted(email)))
			.andExpect(status().isCreated());
		String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.accessToken");
	}
}
