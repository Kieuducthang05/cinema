package vn.edu.uet.cinema;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"))
			// Test data is disposable. Use the Docker VM's memory and allow slower Desktop startup.
			.withTmpFs(Map.of("/var/lib/postgresql/data", "rw,size=256m"))
			.withStartupTimeout(Duration.ofMinutes(2));
	}

}
