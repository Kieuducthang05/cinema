package vn.edu.uet.cinema.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import vn.edu.uet.cinema.TestcontainersConfiguration;

/** The A benchmark uses memory delivery, so readiness must not require an unused SMTP server. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
	"app.email.delivery=memory", "app.email.worker-enabled=false",
	"spring.mail.host=127.0.0.1", "spring.mail.port=1",
	"spring.mail.properties.mail.smtp.connectiontimeout=100"
})
@ActiveProfiles("benchmark")
@Import(TestcontainersConfiguration.class)
class BenchmarkReadinessTest {

	@LocalServerPort
	private int port;

	@Test
	void memoryBenchmarkIsReadyWithPostgresAndNoSmtpServer() throws Exception {
		try (HttpClient client = HttpClient.newHttpClient()) {
			HttpResponse<String> response = client.send(HttpRequest.newBuilder(
				URI.create("http://127.0.0.1:" + port + "/actuator/health"))
				.timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());

			assertThat(response.statusCode()).isEqualTo(200);
			assertThat(response.body()).contains("\"status\":\"UP\"");
		}
	}
}
