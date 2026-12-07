package vn.edu.uet.cinema.api.ratelimit;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.edu.uet.cinema.TestcontainersConfiguration;

@SpringBootTest(properties = {"app.rate-limit.login-ip.requests=4", "app.rate-limit.login-email.requests=2",
	"app.rate-limit.booking-ip.requests=3", "app.rate-limit.booking-customer.requests=2"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RateLimitApiTest {

	@Autowired MockMvc mvc;
	private final AtomicInteger forwarded = new AtomicInteger();

	@Test
	void loginSharesEmailAcrossSourcesAndCountsInvalidBodiesAgainstIp() throws Exception {
		String email = customer();
		login(email, "192.0.2.1", "password123").andExpect(status().isOk());
		login(email, "192.0.2.1", "wrong-password").andExpect(status().isUnauthorized());
		limited(login(email.toUpperCase(Locale.ROOT), "192.0.2.2", "password123"));

		invalidLogin("192.0.2.1").andExpect(status().isBadRequest());
		invalidLogin("192.0.2.1").andExpect(status().isBadRequest());
		limited(login(customer(), "192.0.2.1", "password123"));
	}

	@Test
	void bookingSharesCustomerAndIpBudgetsAndIgnoresForwardedHeader() throws Exception {
		String first = accessToken(customer(), "192.0.2.10");
		String second = accessToken(customer(), "192.0.2.10");
		String third = accessToken(customer(), "192.0.2.10");

		booking(first, "192.0.2.20").andExpect(status().isBadRequest());
		booking(first, "192.0.2.20").andExpect(status().isBadRequest());
		limited(booking(first, "192.0.2.21"));
		booking(second, "192.0.2.20").andExpect(status().isBadRequest());
		limited(booking(third, "192.0.2.20"));
		booking(third, "192.0.2.21").andExpect(status().isBadRequest());
	}

	private String customer() throws Exception {
		String email = "rate-" + UUID.randomUUID() + "@example.com";
		mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"%s\",\"password\":\"password123\",\"fullName\":\"Test\"}".formatted(email)))
			.andExpect(status().isCreated());
		return email;
	}

	private String accessToken(String email, String ip) throws Exception {
		return JsonPath.read(login(email, ip, "password123").andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString(), "$.accessToken");
	}

	private ResultActions login(String email, String ip, String password) throws Exception {
		return mvc.perform(post("/api/auth/login").with(fromIp(ip))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
	}

	private ResultActions invalidLogin(String ip) throws Exception {
		return mvc.perform(post("/api/auth/login").with(fromIp(ip))
			.contentType(MediaType.APPLICATION_JSON).content("{"));
	}

	private ResultActions booking(String token, String ip) throws Exception {
		return mvc.perform(post("/api/bookings").with(fromIp(ip))
			.header("X-Forwarded-For", "203.0.113." + forwarded.incrementAndGet())
			.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content("{}"));
	}

	private static RequestPostProcessor fromIp(String ip) {
		return request -> {
			request.setRemoteAddr(ip);
			return request;
		};
	}

	private static void limited(ResultActions result) throws Exception {
		result.andExpect(status().isTooManyRequests())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(header().string("Retry-After", matchesPattern("[1-9][0-9]*")))
			.andExpect(jsonPath("$.code").value("RATE_LIMITED"));
	}
}
