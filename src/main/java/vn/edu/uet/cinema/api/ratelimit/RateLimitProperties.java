package vn.edu.uet.cinema.api.ratelimit;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.rate-limit")
public record RateLimitProperties(boolean enabled, int keysPerPolicy, Rule loginIp, Rule loginEmail,
	Rule bookingIp, Rule bookingCustomer, Rule resendCustomer) {

	public RateLimitProperties {
		if (keysPerPolicy < 1) {
			throw new IllegalArgumentException("Rate limit key capacity must be positive");
		}
	}

	public record Rule(int requests, Duration window) {
		public Rule {
			if (requests < 1 || window == null || window.isZero() || window.isNegative()) {
				throw new IllegalArgumentException("Each rate limit requires a positive request count and window");
			}
		}
	}
}
