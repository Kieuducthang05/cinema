package vn.edu.uet.cinema.api.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import vn.edu.uet.cinema.TestcontainersConfiguration;
import vn.edu.uet.cinema.business.auditorium.Auditorium;
import vn.edu.uet.cinema.business.auditorium.AuditoriumService;
import vn.edu.uet.cinema.business.cinema.CinemaService;
import vn.edu.uet.cinema.business.movie.AgeRating;
import vn.edu.uet.cinema.business.movie.MovieService;
import vn.edu.uet.cinema.business.payment.ClaimedRefund;
import vn.edu.uet.cinema.business.payment.RefundRequest;
import vn.edu.uet.cinema.business.payment.RefundRequestRepository;
import vn.edu.uet.cinema.business.payment.RefundService;
import vn.edu.uet.cinema.business.payment.RefundStatus;
import vn.edu.uet.cinema.business.payment.RefundTransactionPort;
import vn.edu.uet.cinema.business.showtime.ShowtimeService;
import vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter;
import vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter.RefundBehavior;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RefundWorkerAndEndToEndTest {

	@Autowired MockMvc mvc;
	@Autowired MovieService movies;
	@Autowired CinemaService cinemas;
	@Autowired AuditoriumService auditoriums;
	@Autowired ShowtimeService showtimes;
	@Autowired RefundService refundService;
	@Autowired RefundTransactionPort refundTxPort;
	@Autowired RefundRequestRepository refundRequests;
	@Autowired FakePaymentAdapter fakePaymentAdapter;

	@BeforeEach
	void resetFakeGateway() {
		fakePaymentAdapter.reset();
	}

	@Test
	void bt08WorkerRecoversExpiredLeaseAndUsesQueryBeforeRetryWithoutDoubleRefund() throws Exception {
		Auditorium hall = auditorium();
		String customerToken = customer();
		String adminToken = adminToken();

		// 1. Crash after claim -> expired lease is reclaimed and refunded exactly once
		UUID showtime1 = showtime(hall);
		String booking1 = createBooking(customerToken, showtime1, hall.seats().get(0).id());
		payViaWebhook(customerToken, booking1, "evt-bt08-1", "fake_tx_bt08_1", 100_000L);
		cancelShowtime(adminToken, showtime1);

		RefundRequest initial1 = refundRequests.findByBookingId(UUID.fromString(booking1)).orElseThrow();
		Instant t0 = Instant.now();
		List<ClaimedRefund> crashedClaim = refundTxPort.claimNextBatch("fake", 10, Duration.ofMinutes(2), t0);
		assertThat(crashedClaim).hasSize(1);
		assertThat(crashedClaim.get(0).refund().id()).isEqualTo(initial1.id());
		assertThat(crashedClaim.get(0).refund().status()).isEqualTo(RefundStatus.PROCESSING);

		// Before lease expiry, another worker cannot claim it
		assertThat(refundTxPort.claimNextBatch("fake", 10, Duration.ofMinutes(2), t0.plusSeconds(30))).isEmpty();

		// After lease expiry, recovery worker reclaims and succeeds
		int recovered = refundService.processPendingBatch(10, t0.plus(3, ChronoUnit.MINUTES));
		assertThat(recovered).isEqualTo(1);
		assertThat(refundRequests.findById(initial1.id())).get().satisfies(r -> {
			assertThat(r.status()).isEqualTo(RefundStatus.SUCCEEDED);
			assertThat(r.providerRefundId()).startsWith("fake_refund_");
		});
		assertThat(fakePaymentAdapter.createdRefundCount()).isEqualTo(1);

		// 2. Timeout after provider accepted refund -> queryRefund recovers without creating a second refund
		UUID showtime2 = showtime(hall);
		String booking2 = createBooking(customerToken, showtime2, hall.seats().get(1).id());
		payViaWebhook(customerToken, booking2, "evt-bt08-2", "fake_tx_bt08_2", 100_000L);
		cancelShowtime(adminToken, showtime2);

		RefundRequest refund2 = refundRequests.findByBookingId(UUID.fromString(booking2)).orElseThrow();
		fakePaymentAdapter.setRefundBehavior(refund2.idempotencyKey(), RefundBehavior.TIMEOUT_AFTER_PROVIDER_REFUNDED);

		refundService.processPendingBatch(10, t0.plus(4, ChronoUnit.MINUTES));
		assertThat(refundRequests.findById(refund2.id())).get().satisfies(r -> {
			assertThat(r.status()).isEqualTo(RefundStatus.REQUESTED);
			assertThat(r.attemptCount()).isEqualTo(1);
		});

		// Second run queries provider using the same idempotencyKey and marks SUCCEEDED
		refundService.processPendingBatch(10, t0.plus(5, ChronoUnit.MINUTES));
		assertThat(refundRequests.findById(refund2.id())).get()
			.extracting(RefundRequest::status).isEqualTo(RefundStatus.SUCCEEDED);
		assertThat(fakePaymentAdapter.createdRefundCount()).isEqualTo(2);

		// 3. Terminal failure transitions to FAILED and surfaces in GET /payment
		UUID showtime3 = showtime(hall);
		String booking3 = createBooking(customerToken, showtime3, hall.seats().get(2).id());
		payViaWebhook(customerToken, booking3, "evt-bt08-3", "fake_tx_bt08_3", 120_000L);
		cancelShowtime(adminToken, showtime3);

		RefundRequest refund3 = refundRequests.findByBookingId(UUID.fromString(booking3)).orElseThrow();
		fakePaymentAdapter.setRefundBehavior(refund3.idempotencyKey(), RefundBehavior.TERMINAL_ERROR);
		refundService.processPendingBatch(10, t0.plus(6, ChronoUnit.MINUTES));

		mvc.perform(get("/api/bookings/" + booking3 + "/payment")
				.header("Authorization", "Bearer " + customerToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.bookingStatus").value("CANCELLED"))
			.andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
			.andExpect(jsonPath("$.refund.status").value("FAILED"));
	}

	@Test
	void bt09EndToEndDemoCheckoutWebhookShowtimeCancelAndFullRefund() throws Exception {
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);
		String customerToken = customer();
		String adminToken = adminToken();

		// 1. Hold 2 seats (STANDARD 100k + VIP 120k = 220k VND)
		UUID seatA1 = hall.seats().get(0).id();
		UUID seatB1 = hall.seats().get(2).id();
		String bookingBody = mvc.perform(post("/api/bookings")
				.header("Authorization", "Bearer " + customerToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"showtimeId\":\"%s\",\"seatIds\":[\"%s\",\"%s\"]}".formatted(showtimeId, seatA1, seatB1)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.totalPrice").value(220_000))
			.andReturn().getResponse().getContentAsString();
		String bookingId = JsonPath.read(bookingBody, "$.id");

		// 2. Initiate checkout
		String checkoutBody = mvc.perform(post("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + customerToken))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.paymentStatus").value("PENDING"))
			.andExpect(jsonPath("$.amount").value(220_000))
			.andExpect(jsonPath("$.currency").value("VND"))
			.andReturn().getResponse().getContentAsString();
		String merchantRef = JsonPath.read(checkoutBody, "$.merchantReference");

		// 3. Receive signed webhook -> booking CONFIRMED, seats SOLD
		byte[] webhookBody = webhookJson("evt-bt09-e2e", merchantRef, "fake_tx_bt09", "SUCCEEDED", 220_000L, "VND");
		mvc.perform(post("/api/payments/webhook/fake")
				.header(FakePaymentAdapter.SIGNATURE_HEADER, fakePaymentAdapter.signWebhookPayload(webhookBody))
				.contentType(MediaType.APPLICATION_JSON)
				.content(webhookBody))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.outcome").value("APPLIED"));

		mvc.perform(get("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + customerToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"))
			.andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
			.andExpect(jsonPath("$.refund").doesNotExist());

		mvc.perform(get("/api/showtimes/" + showtimeId + "/seats"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].status").value("SOLD"))
			.andExpect(jsonPath("$[2].status").value("SOLD"));

		// 4. Admin cancels showtime -> booking CANCELLED, refund REQUESTED
		cancelShowtime(adminToken, showtimeId);

		mvc.perform(get("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + customerToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.bookingStatus").value("CANCELLED"))
			.andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
			.andExpect(jsonPath("$.refund.status").value("REQUESTED"))
			.andExpect(jsonPath("$.refund.amount").value(220_000))
			.andExpect(jsonPath("$.refund.reason").value("SHOWTIME_CANCELLED"));

		// 5. RefundWorker executes refund -> refund SUCCEEDED (and re-running worker does not create another refund)
		refundService.processPendingBatch(10, Instant.now().plusSeconds(1));
		int countAfterRefund = fakePaymentAdapter.createdRefundCount();
		refundService.processPendingBatch(10, Instant.now().plusSeconds(5));
		assertThat(fakePaymentAdapter.createdRefundCount()).isEqualTo(countAfterRefund);

		mvc.perform(get("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + customerToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.bookingStatus").value("CANCELLED"))
			.andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
			.andExpect(jsonPath("$.refund.status").value("SUCCEEDED"))
			.andExpect(jsonPath("$.refund.amount").value(220_000))
			.andExpect(jsonPath("$.refund.reason").value("SHOWTIME_CANCELLED"));
		assertThat(refundRequests.findByBookingId(UUID.fromString(bookingId))).get()
			.extracting(RefundRequest::providerRefundId).isNotNull();
	}

	private void payViaWebhook(String customerToken, String bookingId, String eventId, String providerTxId, long amount)
		throws Exception {
		String checkoutBody = mvc.perform(post("/api/bookings/" + bookingId + "/payment")
				.header("Authorization", "Bearer " + customerToken))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		String merchantRef = JsonPath.read(checkoutBody, "$.merchantReference");
		byte[] webhookBody = webhookJson(eventId, merchantRef, providerTxId, "SUCCEEDED", amount, "VND");
		mvc.perform(post("/api/payments/webhook/fake")
				.header(FakePaymentAdapter.SIGNATURE_HEADER, fakePaymentAdapter.signWebhookPayload(webhookBody))
				.contentType(MediaType.APPLICATION_JSON)
				.content(webhookBody))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.outcome").value("APPLIED"));
	}

	private void cancelShowtime(String adminToken, UUID showtimeId) throws Exception {
		mvc.perform(post("/api/showtimes/" + showtimeId + "/cancellation")
				.header("Authorization", "Bearer " + adminToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"reason\":\"EQUIPMENT_FAILURE\",\"note\":\"Projector failure\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CANCELLED"));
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

	private static byte[] webhookJson(String eventId, String merchantReference, String providerTxId,
		String status, long amount, String currency) {
		return """
			{
			  "eventId": "%s",
			  "merchantReference": "%s",
			  "providerTransactionId": "%s",
			  "status": "%s",
			  "amount": %d,
			  "currency": "%s"
			}
			""".formatted(eventId, merchantReference, providerTxId, status, amount, currency)
			.getBytes(StandardCharsets.UTF_8);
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
		String email = "refund-" + UUID.randomUUID() + "@example.com";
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
