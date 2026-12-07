package vn.edu.uet.cinema.api.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import vn.edu.uet.cinema.api.ratelimit.RateLimitProperties.Rule;
import vn.edu.uet.cinema.business.RequestLimitExceededException;

class ApiRateLimiterTest {

	private final AtomicLong now = new AtomicLong();

	@Test
	void blocksBothDimensionsAndReportsTheLongestWait() {
		ApiRateLimiter limiter = limiter(10);
		limiter.login("source", "customer@example.com");
		limitedFor(60, () -> limiter.login("second", " CUSTOMER@example.COM "));
		limiter.login("source", "other@example.com");
		limitedFor(300, () -> limiter.login("source", "customer@example.com"));
		now.addAndGet(Duration.ofMinutes(1).toNanos());
		limiter.login("second", "customer@example.com");
		limitedFor(240, () -> limiter.login("source", "third@example.com"));
		now.addAndGet(Duration.ofMinutes(4).toNanos());
		limiter.login("source", "customer@example.com");
	}

	@Test
	void reclaimsExpiredKeysAndKeepsExistingKeysAtCapacity() {
		ApiRateLimiter limiter = limiter(1);
		limiter.booking("source", "customer");
		limitedFor(60, () -> limiter.booking("independent", "another-customer"));
		limiter.booking("source", "customer");
		now.addAndGet(Duration.ofMinutes(1).toNanos());
		limiter.booking("independent", "another-customer");
	}

	@Test
	void admitsOnlyTheLastTurnUnderConcurrencyAndIsolatesResend() throws Exception {
		ApiRateLimiter limiter = limiter(10);
		limiter.booking("source", "customer");
		List<Callable<Boolean>> calls = IntStream.range(0, 12)
			.mapToObj(i -> (Callable<Boolean>) () -> {
				try {
					limiter.booking("source", "customer");
					return true;
				} catch (RequestLimitExceededException e) {
					return false;
				}
			}).toList();
		try (var executor = Executors.newFixedThreadPool(12)) {
			int accepted = 0;
			for (Future<Boolean> result : executor.invokeAll(calls)) {
				if (result.get()) {
					accepted++;
				}
			}
			assertThat(accepted).isEqualTo(1);
		}
		limiter.resend("customer");
		limitedFor(3600, () -> limiter.resend("customer"));
		limiter.login("source", "customer@example.com");
	}

	private ApiRateLimiter limiter(int keys) {
		Rule booking = new Rule(2, Duration.ofMinutes(1));
		return new ApiRateLimiter(new RateLimitProperties(true, keys, new Rule(2, Duration.ofMinutes(5)),
			new Rule(1, Duration.ofMinutes(1)), booking, booking, new Rule(1, Duration.ofHours(1))), now::get);
	}

	private static void limitedFor(long seconds, Runnable request) {
		assertThatExceptionOfType(RequestLimitExceededException.class).isThrownBy(request::run)
			.satisfies(exception -> {
				assertThat(exception.code()).isEqualTo("RATE_LIMITED");
				assertThat(exception.retryAfter()).isEqualTo(seconds);
			});
	}
}
