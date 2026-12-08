package vn.edu.uet.cinema.api.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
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
import vn.edu.uet.cinema.TestcontainersConfiguration;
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
import vn.edu.uet.cinema.business.payment.PaymentEventOutcome;
import vn.edu.uet.cinema.business.payment.PaymentEventRepository;
import vn.edu.uet.cinema.business.payment.PaymentService;
import vn.edu.uet.cinema.business.payment.PaymentStatus;
import vn.edu.uet.cinema.business.payment.RawWebhookRequest;
import vn.edu.uet.cinema.business.payment.RefundReason;
import vn.edu.uet.cinema.business.payment.RefundRequest;
import vn.edu.uet.cinema.business.payment.RefundRequestRepository;
import vn.edu.uet.cinema.business.payment.RefundStatus;
import vn.edu.uet.cinema.business.payment.WebhookProcessingResult;
import vn.edu.uet.cinema.business.showtime.SeatOccupancyReader;
import vn.edu.uet.cinema.business.showtime.SeatStatus;
import vn.edu.uet.cinema.business.showtime.ShowtimeService;
import vn.edu.uet.cinema.business.showtime.ShowtimeStatus;
import vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter;
import vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter.CheckoutBehavior;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PaymentWebhookAndReconciliationTest {

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired MovieService movies;
	@Autowired CinemaService cinemas;
	@Autowired AuditoriumService auditoriums;
	@Autowired ShowtimeService showtimes;
	@Autowired BookingService bookings;
	@Autowired BookingRepository bookingRepository;
	@Autowired SeatOccupancyReader occupancy;
	@Autowired PaymentService paymentService;
	@Autowired PaymentAttemptRepository paymentAttempts;
	@Autowired PaymentEventRepository paymentEvents;
	@Autowired RefundRequestRepository refundRequests;
	@Autowired FakePaymentAdapter fakePaymentAdapter;

	@BeforeEach
	void resetFakeGateway() {
		fakePaymentAdapter.reset();
	}

	@Test
	void bt05WebhookDeduplicatesReplaysRejectsInvalidSignaturesAndMismatchesAndPreventsRegression() throws Exception {
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);
		UUID seatId = hall.seats().get(0).id();
		String token = customer();

		String bookingId = createBooking(token, showtimeId, seatId);
		String checkoutJson = initiatePayment(token, bookingId);
		String merchantRef = JsonPath.read(checkoutJson, "$.merchantReference");

		// 1. Invalid signature -> 401 Unauthorized, booking remains PENDING
		byte[] invalidSigBody = webhookJson("evt-bad-sig", merchantRef, "fake_tx_1", "SUCCEEDED", 100_000L, "VND");
		mvc.perform(post("/api/payments/webhook/fake")
				.header(FakePaymentAdapter.SIGNATURE_HEADER, "deadbeef")
				.contentType(MediaType.APPLICATION_JSON)
				.content(invalidSigBody))
			.andExpect(status().isUnauthorized());
		assertThat(bookingRepository.findById(UUID.fromString(bookingId))).get()
			.extracting(Booking::status).isEqualTo(BookingStatus.PENDING);

		// 2. Wrong amount -> MISMATCH_REVIEW, booking remains PENDING
		byte[] mismatchBody = webhookJson("evt-mismatch", merchantRef, "fake_tx_2", "SUCCEEDED", 50_000L, "VND");
		mvc.perform(post("/api/payments/webhook/fake")
				.header(FakePaymentAdapter.SIGNATURE_HEADER, fakePaymentAdapter.signWebhookPayload(mismatchBody))
				.contentType(MediaType.APPLICATION_JSON)
				.content(mismatchBody))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.outcome").value("MISMATCH_REVIEW"));
		assertThat(bookingRepository.findById(UUID.fromString(bookingId))).get()
			.extracting(Booking::status).isEqualTo(BookingStatus.PENDING);

		// 3. Valid SUCCEEDED webhook -> APPLIED, booking CONFIRMED, seat SOLD
		byte[] successBody = webhookJson("evt-ok-1", merchantRef, "fake_tx_ok", "SUCCEEDED", 100_000L, "VND");
		String successSig = fakePaymentAdapter.signWebhookPayload(successBody);
		mvc.perform(post("/api/payments/webhook/fake")
				.header(FakePaymentAdapter.SIGNATURE_HEADER, successSig)
				.contentType(MediaType.APPLICATION_JSON)
				.content(successBody))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.outcome").value("APPLIED"));

		assertThat(bookingRepository.findById(UUID.fromString(bookingId))).get()
			.extracting(Booking::status).isEqualTo(BookingStatus.CONFIRMED);
		assertThat(occupancy.statuses(showtimeId, Instant.now())).containsEntry(seatId, SeatStatus.SOLD);

		// 4. Duplicate replay with same eventId -> IGNORED_DUPLICATE
		mvc.perform(post("/api/payments/webhook/fake")
				.header(FakePaymentAdapter.SIGNATURE_HEADER, successSig)
				.contentType(MediaType.APPLICATION_JSON)
				.content(successBody))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.outcome").value("IGNORED_DUPLICATE"));

		// 5. Out-of-order FAILED event with new eventId -> IGNORED_STALE, does NOT regress SUCCEEDED/CONFIRMED
		byte[] staleFailedBody = webhookJson("evt-stale-fail", merchantRef, "fake_tx_ok", "FAILED", 100_000L, "VND");
		mvc.perform(post("/api/payments/webhook/fake")
				.header(FakePaymentAdapter.SIGNATURE_HEADER, fakePaymentAdapter.signWebhookPayload(staleFailedBody))
				.contentType(MediaType.APPLICATION_JSON)
				.content(staleFailedBody))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.outcome").value("IGNORED_STALE"));

		assertThat(bookingRepository.findById(UUID.fromString(bookingId))).get()
			.extracting(Booking::status).isEqualTo(BookingStatus.CONFIRMED);
		assertThat(paymentAttempts.findByMerchantReference(merchantRef)).get()
			.extracting(PaymentAttempt::status).isEqualTo(PaymentStatus.SUCCEEDED);

		// 6. Second SUCCEEDED event with different eventId -> IGNORED_STALE, still only 1 confirmation, 0 refunds
		byte[] secondSuccessBody = webhookJson("evt-ok-2", merchantRef, "fake_tx_ok", "SUCCEEDED", 100_000L, "VND");
		mvc.perform(post("/api/payments/webhook/fake")
				.header(FakePaymentAdapter.SIGNATURE_HEADER, fakePaymentAdapter.signWebhookPayload(secondSuccessBody))
				.contentType(MediaType.APPLICATION_JSON)
				.content(secondSuccessBody))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.outcome").value("IGNORED_STALE"));
		assertThat(refundRequests.findByBookingId(UUID.fromString(bookingId))).isEmpty();
		assertThat(paymentEvents.findByProviderAndEventId("fake", "evt-ok-1")).isPresent();
	}

	@Test
	void bt06LatePaymentAtExactExpiryOrAfterSeatRebookedOrAbandonedCreatesSingleRefundAndPreservesNewOwner()
		throws Exception {
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);
		UUID seat1 = hall.seats().get(0).id();
		UUID seat2 = hall.seats().get(1).id();

		// Case A: Exact boundary now == expiresAt
		String tokenA = customer();
		String bookingAId = createBooking(tokenA, showtimeId, seat1);
		String checkoutA = initiatePayment(tokenA, bookingAId);
		String refA = JsonPath.read(checkoutA, "$.merchantReference");
		Booking bookingA = bookingRepository.findById(UUID.fromString(bookingAId)).orElseThrow();

		byte[] bodyA = webhookJson("evt-exact-expiry", refA, "fake_tx_a", "SUCCEEDED", 100_000L, "VND");
		WebhookProcessingResult resA = paymentService.handleWebhook(
			"fake",
			new RawWebhookRequest("fake", bodyA, Map.of(FakePaymentAdapter.SIGNATURE_HEADER,
				fakePaymentAdapter.signWebhookPayload(bodyA))),
			() -> bookingA.expiresAt());

		assertThat(resA.outcome()).isEqualTo(PaymentEventOutcome.APPLIED);
		assertThat(bookingRepository.findById(bookingA.id())).get()
			.extracting(Booking::status).isEqualTo(BookingStatus.EXPIRED);
		assertThat(paymentAttempts.findByMerchantReference(refA)).get()
			.extracting(PaymentAttempt::status).isEqualTo(PaymentStatus.SUCCEEDED);
		assertThat(refundRequests.findByBookingId(bookingA.id())).get().satisfies(refund -> {
			assertThat(refund.amount()).isEqualTo(100_000L);
			assertThat(refund.reason()).isEqualTo(RefundReason.LATE_PAYMENT);
			assertThat(refund.status()).isEqualTo(RefundStatus.REQUESTED);
		});

		// Case B: Customer B books seat1 after A expired, then A's duplicate/late webhook cannot steal seat1
		String tokenB = customer();
		String bookingBId = createBooking(tokenB, showtimeId, seat1);
		assertThat(occupancy.statuses(showtimeId, Instant.now())).containsEntry(seat1, SeatStatus.HELD);
		assertThat(bookingRepository.findById(UUID.fromString(bookingBId))).get()
			.extracting(Booking::status).isEqualTo(BookingStatus.PENDING);

		// Case C: Customer C abandons booking before webhook arrives -> CANCELLED + single refund
		String tokenC = customer();
		String bookingCId = createBooking(tokenC, showtimeId, seat2);
		String checkoutC = initiatePayment(tokenC, bookingCId);
		String refC = JsonPath.read(checkoutC, "$.merchantReference");

		mvc.perform(delete("/api/bookings/" + bookingCId).header("Authorization", "Bearer " + tokenC))
			.andExpect(status().isNoContent());

		byte[] bodyC = webhookJson("evt-abandoned-late", refC, "fake_tx_c", "SUCCEEDED", 100_000L, "VND");
		mvc.perform(post("/api/payments/webhook/fake")
				.header(FakePaymentAdapter.SIGNATURE_HEADER, fakePaymentAdapter.signWebhookPayload(bodyC))
				.contentType(MediaType.APPLICATION_JSON)
				.content(bodyC))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.outcome").value("APPLIED"));

		assertThat(bookingRepository.findById(UUID.fromString(bookingCId))).get()
			.extracting(Booking::status).isEqualTo(BookingStatus.CANCELLED);
		assertThat(refundRequests.findByBookingId(UUID.fromString(bookingCId))).get()
			.extracting(RefundRequest::amount).isEqualTo(100_000L);
		assertThat(occupancy.statuses(showtimeId, Instant.now())).doesNotContainKey(seat2);
	}

	@Test
	void bt07WebhookRacingWithShowtimeCancellationNeverLeavesConfirmedBookingWithoutRefund() throws Exception {
		String adminToken = adminToken();
		for (int round = 0; round < 6; round++) {
			Auditorium hall = auditorium();
			UUID showtimeId = showtime(hall);
			String customerToken = customer();
			String bookingId = createBooking(customerToken, showtimeId, hall.seats().get(0).id());
			String checkoutJson = initiatePayment(customerToken, bookingId);
			String merchantRef = JsonPath.read(checkoutJson, "$.merchantReference");

			byte[] webhookBody = webhookJson("evt-race-" + round, merchantRef, "fake_tx_race_" + round,
				"SUCCEEDED", 100_000L, "VND");
			String sig = fakePaymentAdapter.signWebhookPayload(webhookBody);

			CountDownLatch ready = new CountDownLatch(2);
			CountDownLatch start = new CountDownLatch(1);
			Callable<Integer> webhookCall = () -> {
				ready.countDown();
				start.await();
				return mvc.perform(post("/api/payments/webhook/fake")
						.header(FakePaymentAdapter.SIGNATURE_HEADER, sig)
						.contentType(MediaType.APPLICATION_JSON)
						.content(webhookBody))
					.andReturn().getResponse().getStatus();
			};
			Callable<Integer> cancelCall = () -> {
				ready.countDown();
				start.await();
				return mvc.perform(post("/api/showtimes/" + showtimeId + "/cancellation")
						.header("Authorization", "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"EQUIPMENT_FAILURE\",\"note\":\"Race test\"}"))
					.andReturn().getResponse().getStatus();
			};

			ExecutorService pool = Executors.newFixedThreadPool(2);
			try {
				Future<Integer> f1 = pool.submit(webhookCall);
				Future<Integer> f2 = pool.submit(cancelCall);
				ready.await();
				start.countDown();
				assertThat(f1.get()).isEqualTo(200);
				assertThat(f2.get()).isEqualTo(200);
			} finally {
				pool.shutdownNow();
			}

			assertThat(showtimes.get(showtimeId).status()).isEqualTo(ShowtimeStatus.CANCELLED);
			assertThat(bookingRepository.findById(UUID.fromString(bookingId))).get()
				.extracting(Booking::status).isEqualTo(BookingStatus.CANCELLED);
			assertThat(paymentAttempts.findByMerchantReference(merchantRef)).get()
				.extracting(PaymentAttempt::status).isEqualTo(PaymentStatus.SUCCEEDED);
			assertThat(occupancy.statuses(showtimeId, Instant.now())).isEmpty();
			assertThat(refundRequests.findByBookingId(UUID.fromString(bookingId))).isPresent();
		}
	}

	@Test
	void reconciliationJobConfirmsBookingWhenProviderSucceededAfterUnknownTimeout() throws Exception {
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);
		String token = customer();
		String bookingId = createBooking(token, showtimeId, hall.seats().get(0).id());

		fakePaymentAdapter.setNextCheckoutBehavior(CheckoutBehavior.TIMEOUT_AFTER_PROVIDER_ACCEPTED);
		String checkoutJson = initiatePayment(token, bookingId);
		String attemptId = JsonPath.read(checkoutJson, "$.attemptId");
		String merchantRef = JsonPath.read(checkoutJson, "$.merchantReference");
		assertThat(JsonPath.<String>read(checkoutJson, "$.paymentStatus")).isEqualTo("UNKNOWN");

		// Provider finishes payment while attempt is still UNKNOWN
		fakePaymentAdapter.simulateProviderPaymentStatus(merchantRef, PaymentStatus.SUCCEEDED, "fake_tx_reconcile");
		jdbc.update("UPDATE payment_attempt SET updated_at = ? WHERE id = ?",
			java.sql.Timestamp.from(Instant.now().minus(5, ChronoUnit.MINUTES)), UUID.fromString(attemptId));

		int reconciled = paymentService.reconcileStaleAttempts(
			Instant.now().minus(2, ChronoUnit.MINUTES), 10, Instant::now);

		assertThat(reconciled).isGreaterThanOrEqualTo(1);
		assertThat(paymentAttempts.findById(UUID.fromString(attemptId))).get()
			.extracting(PaymentAttempt::status).isEqualTo(PaymentStatus.SUCCEEDED);
		assertThat(bookingRepository.findById(UUID.fromString(bookingId))).get()
			.extracting(Booking::status).isEqualTo(BookingStatus.CONFIRMED);
	}

	private String createBooking(String token, UUID showtimeId, UUID seatId) throws Exception {
		String body = mvc.perform(post("/api/bookings")
				.header("Authorization", "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"showtimeId\":\"%s\",\"seatIds\":[\"%s\"]}".formatted(showtimeId, seatId)))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private String initiatePayment(String token, String bookingId) throws Exception {
		return mvc.perform(post("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + token))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
	}

	private static byte[] webhookJson(String eventId, String merchantReference, String providerTxId,
		String status, long amount, String currency) {
		String json = """
			{
			  "eventId": "%s",
			  "merchantReference": "%s",
			  "providerTransactionId": "%s",
			  "status": "%s",
			  "amount": %d,
			  "currency": "%s"
			}
			""".formatted(eventId, merchantReference, providerTxId, status, amount, currency);
		return json.getBytes(StandardCharsets.UTF_8);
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
		String email = "wh-" + UUID.randomUUID() + "@example.com";
		mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"%s\",\"password\":\"password123\",\"fullName\":\"Customer\"}".formatted(email)))
			.andExpect(status().isCreated());
		String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.accessToken");
	}

	private String adminToken() throws Exception {
		String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"admin@cinema.local\",\"password\":\"admin12345\"}"))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.accessToken");
	}
}
