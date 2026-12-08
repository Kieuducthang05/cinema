package vn.edu.uet.cinema.persistence.payment.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.booking.BookingStatus;
import vn.edu.uet.cinema.business.payment.PaymentAttempt;
import vn.edu.uet.cinema.business.payment.PaymentStatus;
import vn.edu.uet.cinema.business.payment.PaymentSummary;

class RedisPaymentStatusCacheTest {

	@Test
	@SuppressWarnings("unchecked")
	void cachesAndEvictsPaymentSummaryAndFailsOpenOnRedisErrors() {
		StringRedisTemplate redis = mock(StringRedisTemplate.class);
		ValueOperations<String, String> ops = mock(ValueOperations.class);
		when(redis.opsForValue()).thenReturn(ops);

		ObjectMapper mapper = new ObjectMapper();
		Duration ttl = Duration.ofSeconds(5);
		RedisPaymentStatusCache cache = new RedisPaymentStatusCache(redis, mapper, ttl);

		UUID bookingId = UUID.randomUUID();
		Instant now = Instant.parse("2026-12-08T10:00:00Z");
		PaymentAttempt attempt = new PaymentAttempt(
			UUID.randomUUID(), bookingId, "fake", "CIN-1", "fake_ref", null,
			PaymentStatus.PENDING, 100_000L, "VND", "http://localhost:8080/fake/1",
			now.plusSeconds(600), null, null, null, now, now);
		PaymentSummary summary = new PaymentSummary(bookingId, BookingStatus.PENDING, attempt, null, false);

		String json = mapper.writeValueAsString(summary);
		cache.put(bookingId, summary);
		verify(ops).set(eq("cinema:payment:summary:" + bookingId), eq(json), eq(ttl));

		when(ops.get("cinema:payment:summary:" + bookingId)).thenReturn(json);
		assertThat(cache.get(bookingId)).contains(summary);

		cache.evict(bookingId);
		verify(redis).delete("cinema:payment:summary:" + bookingId);

		// Fail-open when Redis is unavailable
		when(ops.get(any())).thenThrow(new RedisConnectionFailureException("Redis down"));
		assertThat(cache.get(bookingId)).isEmpty();
	}
}
