package vn.edu.uet.cinema.api.payment;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.TestcontainersConfiguration;
import vn.edu.uet.cinema.business.auditorium.AuditoriumService;
import vn.edu.uet.cinema.business.cinema.CinemaService;
import vn.edu.uet.cinema.business.movie.AgeRating;
import vn.edu.uet.cinema.business.movie.MovieService;
import vn.edu.uet.cinema.business.payment.PaymentService;
import vn.edu.uet.cinema.business.payment.RefundService;
import vn.edu.uet.cinema.business.showtime.CancellationReason;
import vn.edu.uet.cinema.business.showtime.ShowtimeService;
import vn.edu.uet.cinema.persistence.payment.gateway.sepay.SePayPaymentAdapter;

@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, SePayIntegrationTest.Gateway.class})
class SePayIntegrationTest {
	private static final String KEY = "test-only-sepay-secret-123";
	private static final String BANK = "12345678-1111-4222-8333-444444444444";
	private static final String HOST = "https://sepay.invalid/v2";
	private static final String BASE = HOST + "/bank-accounts/" + BANK;
	private static final String WEBHOOK = "/api/payments/webhook/sepay";
	private static final String VA = "SBSEPAYORD12345";

	@TestConfiguration(proxyBeanMethods = false)
	static class Gateway {
		private final RestClient.Builder client = RestClient.builder().baseUrl(HOST);
		private final MockRestServiceServer server = MockRestServiceServer.bindTo(client).build();

		@Bean
		@Primary
		SePayPaymentAdapter testSePay(Clock clock, ObjectMapper mapper) {
			return new SePayPaymentAdapter(clock, BANK, KEY, client.build(), mapper);
		}
	}

	@Autowired MockMvc mvc;
	@Autowired Clock applicationClock;
	@Autowired PaymentService payments;
	@Autowired Gateway gateway;
	@Autowired MovieService movies;
	@Autowired CinemaService cinemas;
	@Autowired AuditoriumService auditoriums;
	@Autowired ShowtimeService showtimes;
	@Autowired RefundService refunds;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper mapper;

	private String reference;
	private String payment;
	private String auth;
	private UUID showtime;
	private final String order = UUID.randomUUID().toString();
	private final String credit = UUID.randomUUID().toString();
	private UUID attempt;

	@AfterEach
	void verifyCalls() {
		try {
			gateway.server.verify();
		} finally {
			gateway.server.reset();
		}
	}

	private void checkout() throws Exception {
		String email = UUID.randomUUID() + "@example.com";
		mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"%s\",\"password\":\"password123\",\"fullName\":\"Test\"}".formatted(email)))
			.andExpect(status().isCreated());
		String login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
			.andReturn().getResponse().getContentAsString();
		auth = "Bearer " + JsonPath.read(login, "$.accessToken");
		var cinema = cinemas.create("Hall " + UUID.randomUUID(), "Address");
		var hall = auditoriums.create(cinema.id(), "Screen", 2, 2, List.of("B"), List.of());
		var movie = movies.create("Film", "Synopsis", 90, "Drama", AgeRating.P, LocalDate.parse("2026-09-01"), "poster");
		showtime = showtimes.create(movie.id(), hall.id(), Instant.now().plus(1, ChronoUnit.DAYS), 100_000).id();
		String hold = mvc.perform(post("/api/bookings").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
			.content("{\"showtimeId\":\"%s\",\"seatIds\":[\"%s\"]}".formatted(showtime, hall.seats().getFirst().id())))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		payment = "/api/bookings/" + JsonPath.read(hold, "$.id") + "/payment";
		gateway.server.expect(requestTo(BASE + "/orders")).andRespond(req -> {
			assertThat(req.getMethod()).isEqualTo(HttpMethod.POST);
			var body = mapper.readTree(((MockClientHttpRequest) req).getBodyAsBytes());
			reference = body.path("order_code").asString();
			assertThat(reference).matches("CIN[A-F0-9]{32}");
			assertThat(body.path("amount").asLong()).isEqualTo(100000);
			assertThat(body.path("duration").asLong()).isBetween(1L, 600L);
			return json("""
				{"id":"%s","order_code":"%s","va_number":"%s","bank_name":"VietinBank","amount":100000,"status":"Pending",
				 "qr_code":"data:image/png;base64,iVBORw0KGgo=","expired_at":"2099-12-14 19:59:33"}
				""".formatted(order, reference, VA));
		});
		String body = mvc.perform(post(payment).header("Authorization", auth)).andExpect(status().isCreated())
			.andExpect(jsonPath("$.provider").value("sepay")).andReturn().getResponse().getContentAsString();
		attempt = UUID.fromString(JsonPath.read(body, "$.attemptId"));
		assertThat(reference).isEqualTo("CIN" + attempt.toString().replace("-", "").toUpperCase());
		String url = JsonPath.read(body, "$.checkoutUrl");
		assertThat(url).isEqualTo("http://localhost:8080" + payment + "/qr");
		mvc.perform(get(payment + "/qr")).andExpect(status().isUnauthorized());
		var png = mvc.perform(get(payment + "/qr").header("Authorization", auth)).andExpect(status().isOk())
			.andReturn().getResponse();
		assertThat(png.getContentType()).isEqualTo("image/png");
		assertThat(png.getHeader("Cache-Control")).contains("no-store");
		assertThat(png.getContentAsByteArray()).containsExactly(java.util.Base64.getDecoder().decode("iVBORw0KGgo="));
		mvc.perform(post(payment).header("Authorization", auth)).andExpect(status().isOk())
			.andExpect(jsonPath("$.checkoutUrl").value(url));
		gateway.server.verify();
		gateway.server.reset();
	}

	private void state(String booking, String attempt) throws Exception {
		mvc.perform(get(payment).header("Authorization", auth)).andExpect(status().isOk())
			.andExpect(jsonPath("$.bookingStatus").value(booking)).andExpect(jsonPath("$.paymentStatus").value(attempt));
	}

	@Test
	void signedWebhookConfirmsOnceAndLostRefundResponseIsReconciled() throws Exception {
		checkout();
		paid();
		expectRefund(HttpStatus.GATEWAY_TIMEOUT, "");
		gateway.server.expect(requestTo(BASE + "/refunds?order=" + order))
			.andRespond(req -> json("[" + refund("succeeded") + "]"));

		String timestamp = Long.toString(Instant.now().getEpochSecond());
		String body = """
			{"gateway":"VietinBank","accountNumber":"123","subAccount":"%s","code":"%s","id":5123,
			 "transferAmount":100000,"transferType":"in","referenceCode":"REF123"}
			""".formatted(VA, reference);
		String signature = sign(timestamp, body);
		mvc.perform(event(timestamp, signature, body + " ")).andExpect(status().isUnauthorized());
		mvc.perform(event(timestamp, sign(timestamp, body.replace("100000", "90000")), body.replace("100000", "90000")))
			.andExpect(status().isBadRequest());
		state("PENDING", "PENDING");
		mvc.perform(event(timestamp, signature, body)).andExpect(status().isOk())
			.andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.outcome").value("APPLIED"));
		mvc.perform(event(timestamp, signature, body)).andExpect(status().isOk())
			.andExpect(jsonPath("$.outcome").value("IGNORED_DUPLICATE"));
		cancel();
		var now = Instant.now().plusSeconds(1);
		assertThat(refunds.processPendingBatch(10, now)).isOne();
		assertThat(refunds.processPendingBatch(10, now.plusSeconds(30))).isOne();
		refunded();
	}

	@Test
	void pollWithoutWebhookConfirmsCreditAndQueriesPendingRefundById() throws Exception {
		checkout();
		paid();
		expectRefund(HttpStatus.OK, refund("pending"));
		gateway.server.expect(requestTo(BASE + "/refunds/RF-123")).andRespond(req -> json(refund("succeeded")));
		payments.reconcileAttempt(attempt, Instant::now);
		cancel();
		var now = Instant.now().plusSeconds(1);
		assertThat(refunds.processPendingBatch(10, now)).isOne();
		assertThat(refunds.processPendingBatch(10, now.plusSeconds(30))).isOne();
		refunded();
	}

	@Test
	void missingOrUnmatchedCreditCannotConfirmSeats() throws Exception {
		checkout();
		gateway.server.expect(requestTo(BASE + "/orders/" + order)).andRespond(req -> json(order("Partially", 25000)));
		gateway.server.expect(requestTo(BASE + "/orders/" + order)).andRespond(req -> json(order("Paid", 100000)));
		gateway.server.expect(requestTo(transactions())).andRespond(req -> json("[]"));
		for (int i = 0; i < 2; i++) {
			payments.reconcileAttempt(attempt, Instant::now);
			state("PENDING", "PENDING");
		}
	}

	@Test
	void expiredCheckoutMustNotAdvertiseAClosedQrWhileTheHoldIsLive() throws Exception {
		checkout();
		// The API checks the application clock, which can differ from the Docker database clock.
		jdbc.update("update payment_attempt set checkout_expires_at = ? where id = ?",
			java.sql.Timestamp.from(applicationClock.instant().minusSeconds(1)), attempt);
		mvc.perform(get(payment + "/qr").header("Authorization", auth)).andExpect(status().isNotFound());
		for (var request : List.of(get(payment), post(payment))) {
			mvc.perform(request.header("Authorization", auth)).andExpect(status().isOk())
				.andExpect(jsonPath("$.attemptId").value(attempt.toString()))
				.andExpect(jsonPath("$.bookingStatus").value("PENDING"))
				.andExpect(jsonPath("$.checkoutUrl").doesNotExist());
		}
	}

	@Test
	void multipleCreditsForOneVirtualAccountRequireReview() throws Exception {
		checkout();
		gateway.server.expect(requestTo(BASE + "/orders/" + order)).andRespond(req -> json(order("Paid", 100000)));
		gateway.server.expect(requestTo(transactions())).andRespond(req ->
			json("[" + transfer(credit) + "," + transfer(UUID.randomUUID().toString()) + "]"));
		payments.reconcileAttempt(attempt, Instant::now);
		state("PENDING", "PENDING");
		assertThat(jdbc.queryForObject("select last_error_code from payment_attempt where id = ?", String.class, attempt))
			.isEqualTo("SEPAY_MULTIPLE_CREDITS");
	}

	@Test
	void pendingRefundKeepsPollingTheSameIdPastTheSubmissionRetryLimit() throws Exception {
		checkout();
		paid();
		expectRefund(HttpStatus.OK, refund("pending"));
		for (int i = 0; i < 5; i++) {
			gateway.server.expect(requestTo(BASE + "/refunds/RF-123")).andRespond(req -> json(refund("pending")));
		}
		gateway.server.expect(requestTo(BASE + "/refunds/RF-123"))
			.andRespond(req -> new MockClientHttpResponse(new byte[0], HttpStatus.SERVICE_UNAVAILABLE));
		gateway.server.expect(requestTo(BASE + "/refunds/RF-123")).andRespond(req -> json(refund("succeeded")));
		payments.reconcileAttempt(attempt, Instant::now);
		cancel();
		var now = Instant.now().plusSeconds(1);
		for (int i = 0; i < 8; i++) {
			assertThat(refunds.processPendingBatch(10, now.plus(i, ChronoUnit.HOURS))).isOne();
		}
		refunded();
	}

	private void paid() {
		gateway.server.expect(requestTo(BASE + "/orders/" + order)).andRespond(req -> json(order("Paid", 100000)));
		gateway.server.expect(requestTo(transactions())).andRespond(req -> json("[" + transfer(credit) + "]"));
	}

	private String transfer(String id) {
		return """
			{"id":"%s","transaction_date":"2026-12-14 19:48:21","bank_account_id":"%s","code":"%s",
			"va":"%s","amount_in":100000,"transfer_type":"in","account_number":"123","reference_number":"REF123"}
			""".formatted(id, BANK, reference, VA);
	}

	private String transactions() {
		return HOST + "/transactions?bank_account_id=" + BANK + "&q=" + reference + "&transfer_type=in";
	}

	private String order(String state, int paid) {
		return """
			{"id":"%s","order_code":"%s","amount":100000,"paid_amount":%d,"status":"%s",
			"bank_name":"VietinBank","va":[{"va_number":"%s","amount":100000}]}
			""".formatted(order, reference, paid, state, VA);
	}

	private String refund(String status) {
		return """
			{"order_id":"%s","order_code":"%s","amount":100000,"status":"%s",
			"refund_id":"RF-123","currency":"VND","scope":"full"}
			""".formatted(order, reference, status);
	}

	private void expectRefund(HttpStatus status, String data) {
		gateway.server.expect(requestTo(BASE + "/orders/" + order + "/refund")).andRespond(req -> {
			assertThat(req.getMethod()).isEqualTo(HttpMethod.POST);
			assertThat(req.getHeaders().getFirst("X-Idempotency-Key")).isEqualTo("refund-" + attempt);
			assertThat(((MockClientHttpRequest) req).getBodyAsString()).isEqualTo("{\"refund_amount\":100000}");
			return status.is2xxSuccessful() ? json(data) : new MockClientHttpResponse(new byte[0], status);
		});
	}

	private void cancel() throws Exception {
		state("CONFIRMED", "SUCCEEDED");
		mvc.perform(get(payment + "/qr").header("Authorization", auth)).andExpect(status().isNotFound());
		showtimes.cancel(showtime, CancellationReason.EMERGENCY, null, Instant.now());
	}

	private void refunded() throws Exception {
		state("CANCELLED", "SUCCEEDED");
		mvc.perform(get(payment).header("Authorization", auth)).andExpect(jsonPath("$.refund.status").value("SUCCEEDED"))
			.andExpect(jsonPath("$.refund.amount").value(100000));
		assertThat(jdbc.queryForObject("select count(*) from refund_request where payment_attempt_id = ?",
			Integer.class, attempt)).isOne();
	}

	private static RequestBuilder event(String time, String signature, String body) {
		return post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(body)
			.header("X-SePay-Timestamp", time).header("X-SePay-Signature", signature);
	}

	private static String sign(String timestamp, String body) throws Exception {
		var mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(KEY.getBytes(UTF_8), "HmacSHA256"));
		return "sha256=" + HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(UTF_8)));
	}

	private static MockClientHttpResponse json(String data) {
		byte[] payload = ("{\"status\":\"success\",\"data\":" + data + "}").getBytes(UTF_8);
		var response = new MockClientHttpResponse(payload, HttpStatus.OK);
		response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
		return response;
	}
}
