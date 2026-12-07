package vn.edu.uet.cinema.persistence.booking;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.hold-quota")
public record HoldQuotaProperties(boolean enabled, int limit, Duration window, Duration retention) {

	public HoldQuotaProperties {
		if (limit < 1 || window == null || window.isZero() || window.isNegative()
			|| retention == null || retention.compareTo(window) < 0) {
			throw new IllegalArgumentException("Hold quota requires a positive limit and window, with retention at least the window");
		}
	}
}
