package vn.edu.uet.cinema.persistence.account;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.email-verification")
public record EmailVerificationProperties(Duration ttl, String outboxKey, String from) {
	public EmailVerificationProperties {
		if (ttl == null || ttl.isZero() || ttl.isNegative() || from == null || from.isBlank()) {
			throw new IllegalArgumentException("Email verification requires a positive TTL and sender address");
		}
	}
}
