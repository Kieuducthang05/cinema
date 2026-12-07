package vn.edu.uet.cinema.api.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import vn.edu.uet.cinema.TestcontainersConfiguration;
import vn.edu.uet.cinema.business.account.PasswordHasher;
import vn.edu.uet.cinema.business.auditorium.Auditorium;
import vn.edu.uet.cinema.business.auditorium.AuditoriumService;
import vn.edu.uet.cinema.business.cinema.CinemaService;
import vn.edu.uet.cinema.business.movie.AgeRating;
import vn.edu.uet.cinema.business.movie.MovieService;
import vn.edu.uet.cinema.business.showtime.ShowtimeService;
import vn.edu.uet.cinema.persistence.account.VerificationEmailSender;
import vn.edu.uet.cinema.persistence.account.VerificationEmailWorker;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class EmailVerificationApiTest {

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordHasher passwords;
	@Autowired CinemaService cinemas;
	@Autowired AuditoriumService auditoriums;
	@Autowired MovieService movies;
	@Autowired ShowtimeService showtimes;
	@Autowired VerificationEmailWorker worker;
	@MockitoBean VerificationEmailSender mail;
	private final Map<String, String> delivered = new ConcurrentHashMap<>();

	@BeforeEach
	void captureMail() {
		doAnswer(call -> {
			delivered.put(call.getArgument(0), call.getArgument(1));
			return null;
		}).when(mail).send(anyString(), anyString());
	}

	@Test
	void registrationQueuesEncryptedMailAndTheSameJwtCanBookAfterVerification(CapturedOutput output) throws Exception {
		Customer customer = register();
		Screen screen = screen();
		me(customer).andExpect(jsonPath("$.emailVerified").value(false));
		hold(customer, screen, 0).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));

		byte[] queued = jdbc.queryForObject(
			"select encrypted_token from email_verification_outbox where account_id = ?", byte[].class, customer.id());
		worker.deliverPending();
		String token = delivered.get(customer.email());
		assertThat(token).hasSize(43);
		assertThat(new String(queued, StandardCharsets.ISO_8859_1)).doesNotContain(token);
		assertThat(outboxSize(customer)).isZero();
		verify(token).andExpect(status().isNoContent());
		me(customer).andExpect(jsonPath("$.emailVerified").value(true));
		hold(customer, screen, 0).andExpect(status().isCreated());
		assertThat(output.getAll()).doesNotContain(token);
	}

	@Test
	void expiryRotationAndConcurrentUseReturnTheSameGenericError(CapturedOutput output) throws Exception {
		Customer customer = register();
		worker.deliverPending();
		String replaced = delivered.get(customer.email());
		resend(customer).andExpect(status().isNoContent());
		worker.deliverPending();
		String expired = delivered.get(customer.email());
		assertThat(expired).isNotEqualTo(replaced);
		jdbc.update("update email_verification_token set expires_at = now() - interval '2 minutes' where account_id = ?",
			customer.id());

		String invalid = invalidToken("A".repeat(43));
		assertThat(invalidToken(replaced)).isEqualTo(invalid);
		assertThat(invalidToken(expired)).isEqualTo(invalid);

		resend(customer).andExpect(status().isNoContent());
		worker.deliverPending();
		String fresh = delivered.get(customer.email());
		assertThat(fresh).isNotIn(replaced, expired);
		var start = new CountDownLatch(1);
		try (var threads = Executors.newFixedThreadPool(2)) {
			Callable<MvcResult> consume = () -> {
				start.await();
				return verify(fresh).andReturn();
			};
			var first = threads.submit(consume);
			var second = threads.submit(consume);
			start.countDown();
			var results = List.of(first.get(10, TimeUnit.SECONDS).getResponse(),
				second.get(10, TimeUnit.SECONDS).getResponse());
			assertThat(results).extracting(response -> response.getStatus()).containsExactlyInAnyOrder(204, 400);
			assertThat(results.stream().filter(response -> response.getStatus() == 400).findFirst().orElseThrow()
				.getContentAsString()).isEqualTo(invalid);
		}
		assertThat(invalidToken(fresh)).isEqualTo(invalid);
		resend(customer).andExpect(status().isNoContent());
		assertThat(outboxSize(customer)).isZero();
		resend(customer).andExpect(status().isTooManyRequests())
			.andExpect(header().exists(HttpHeaders.RETRY_AFTER))
			.andExpect(jsonPath("$.code").value("RATE_LIMITED"));
		mvc.perform(post("/api/me/email-verification/resend")).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/me/email-verification/resend")
			.header(HttpHeaders.AUTHORIZATION, bearer(login("admin@cinema.local", "admin12345"))))
			.andExpect(status().isForbidden());
		assertThat(output.getAll()).doesNotContain(replaced, expired, fresh);
	}

	@Test
	void deliveryFailureLeavesTheCommittedAccountAndRetriesWithoutLoggingTheToken(CapturedOutput output)
		throws Exception {
		Customer customer = register();
		AtomicReference<String> failedToken = new AtomicReference<>();
		doAnswer(call -> {
			String token = call.getArgument(1);
			failedToken.set(token);
			throw new IllegalStateException("Simulated SMTP failure " + token);
		}).doAnswer(call -> {
			delivered.put(call.getArgument(0), call.getArgument(1));
			return null;
		}).when(mail).send(eq(customer.email()), anyString());

		worker.deliverPending();
		me(customer).andExpect(jsonPath("$.emailVerified").value(false));
		assertThat(outboxSize(customer)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select attempts from email_verification_outbox where account_id = ?",
			Integer.class, customer.id())).isEqualTo(1);
		jdbc.update("update email_verification_outbox set next_attempt_at = now() - interval '2 minutes' where account_id = ?", customer.id());
		worker.deliverPending();
		assertThat(outboxSize(customer)).isZero();
		assertThat(delivered.get(customer.email())).isEqualTo(failedToken.get());
		assertThat(output.getAll()).doesNotContain(failedToken.get());
	}

	@Test
	void unverifiedLegacyCustomerCanViewPayAndAbandonExistingBookings() throws Exception {
		String email = "legacy-" + UUID.randomUUID() + "@example.com";
		UUID id = UUID.randomUUID();
		jdbc.update("insert into account (id, email, password_hash, full_name, role) values (?, ?, ?, ?, 'CUSTOMER')",
			id, email, passwords.hash("password123"), "Legacy customer");
		Customer legacy = new Customer(id, email, login(email, "password123"));
		Screen screen = screen();
		UUID oldHold = legacyHold(legacy, screen, 0);

		me(legacy).andExpect(jsonPath("$.emailVerified").value(false));
		hold(legacy, screen, 1).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));
		mvc.perform(get("/api/bookings/" + oldHold).header(HttpHeaders.AUTHORIZATION, bearer(legacy.jwt())))
			.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
		mvc.perform(post("/api/bookings/" + oldHold + "/payment").header(HttpHeaders.AUTHORIZATION, bearer(legacy.jwt())))
			.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));

		UUID toAbandon = legacyHold(legacy, screen, 1);
		mvc.perform(delete("/api/bookings/" + toAbandon).header(HttpHeaders.AUTHORIZATION, bearer(legacy.jwt())))
			.andExpect(status().isNoContent());
		hold(legacy, screen, 1).andExpect(status().isForbidden());
		resend(legacy).andExpect(status().isNoContent());
		worker.deliverPending();
		verify(delivered.get(legacy.email())).andExpect(status().isNoContent());
		hold(legacy, screen, 1).andExpect(status().isCreated());
	}

	private Customer register() throws Exception {
		String email = "verify-" + UUID.randomUUID() + "@example.com";
		String body = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"%s\",\"password\":\"password123\",\"fullName\":\"Email test\"}".formatted(email)))
			.andExpect(status().isCreated()).andExpect(jsonPath("$.emailVerified").value(false))
			.andReturn().getResponse().getContentAsString();
		return new Customer(UUID.fromString(JsonPath.read(body, "$.id")), email, login(email, "password123"));
	}

	private String login(String email, String password) throws Exception {
		String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.accessToken");
	}

	private ResultActions me(Customer customer) throws Exception {
		return mvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, bearer(customer.jwt())))
			.andExpect(status().isOk());
	}

	private ResultActions resend(Customer customer) throws Exception {
		return mvc.perform(post("/api/me/email-verification/resend")
			.header(HttpHeaders.AUTHORIZATION, bearer(customer.jwt())));
	}

	private ResultActions verify(String token) throws Exception {
		return mvc.perform(post("/api/auth/email-verification").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"%s\"}".formatted(token)));
	}

	private String invalidToken(String token) throws Exception {
		return verify(token).andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VERIFICATION_TOKEN_INVALID"))
			.andReturn().getResponse().getContentAsString();
	}

	private int outboxSize(Customer customer) {
		return jdbc.queryForObject("select count(*) from email_verification_outbox where account_id = ?",
			Integer.class, customer.id());
	}

	private Screen screen() {
		UUID cinema = cinemas.create("Verification " + UUID.randomUUID(), "Address").id();
		Auditorium hall = auditoriums.create(cinema, "Hall", 2, 2, List.of(), List.of());
		UUID movie = movies.create("Film", "Synopsis", 90, "Drama", AgeRating.P, LocalDate.parse("2026-09-01"),
			"poster").id();
		UUID showtime = showtimes.create(movie, hall.id(), Instant.now().plus(1, ChronoUnit.DAYS), 100_000).id();
		return new Screen(showtime, hall.seats().stream().map(seat -> seat.id()).toList());
	}

	private ResultActions hold(Customer customer, Screen screen, int seat) throws Exception {
		return mvc.perform(post("/api/bookings").header(HttpHeaders.AUTHORIZATION, bearer(customer.jwt()))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"showtimeId\":\"%s\",\"seatIds\":[\"%s\"]}".formatted(screen.showtime(), screen.seats().get(seat))));
	}

	private UUID legacyHold(Customer customer, Screen screen, int seat) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
			insert into booking (id, customer_id, showtime_id, status, created_at, expires_at)
			values (?, ?, ?, 'PENDING', now(), now() + interval '10 minutes')
			""", id, customer.id(), screen.showtime());
		jdbc.update("insert into booked_seat (booking_id, showtime_id, seat_id, price) values (?, ?, ?, 100000)",
			id, screen.showtime(), screen.seats().get(seat));
		return id;
	}

	private static String bearer(String jwt) {
		return "Bearer " + jwt;
	}

	private record Customer(UUID id, String email, String jwt) {
	}

	private record Screen(UUID showtime, List<UUID> seats) {
	}
}
