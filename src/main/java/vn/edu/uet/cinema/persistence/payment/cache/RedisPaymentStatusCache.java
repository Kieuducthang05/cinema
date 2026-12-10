package vn.edu.uet.cinema.persistence.payment.cache;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.payment.PaymentSummary;

/**
 * Fail-open Redis cache for {@code GET /api/bookings/{id}/payment}.
 */
@Component
@ConditionalOnProperty(name = "app.payment.redis.enabled", havingValue = "true")
class RedisPaymentStatusCache implements PaymentStatusCache {

	private static final Logger log = LoggerFactory.getLogger(RedisPaymentStatusCache.class);
	private static final String KEY_PREFIX = "cinema:payment:summary:";

	private final StringRedisTemplate redis;
	private final ObjectMapper objectMapper;
	private final Duration ttl;

	RedisPaymentStatusCache(
		StringRedisTemplate redis,
		ObjectMapper objectMapper,
		@Value("${app.payment.redis.cache-ttl:PT5S}") Duration ttl
	) {
		this.redis = redis;
		this.objectMapper = objectMapper;
		this.ttl = ttl;
	}

	@Override
	public Optional<PaymentSummary> get(UUID bookingId) {
		try {
			String raw = redis.opsForValue().get(key(bookingId));
			if (raw == null || raw.isBlank()) {
				return Optional.empty();
			}
			return Optional.of(objectMapper.readValue(raw, PaymentSummary.class));
		} catch (RuntimeException e) {
			log.debug("Redis cache get failed for booking {} (falling back to DB): {}", bookingId, e.getMessage());
			return Optional.empty();
		}
	}

	@Override
	public void put(UUID bookingId, PaymentSummary summary) {
		try {
			redis.opsForValue().set(key(bookingId), objectMapper.writeValueAsString(summary), ttl);
		} catch (RuntimeException e) {
			log.debug("Redis cache put failed for booking {}: {}", bookingId, e.getMessage());
		}
	}

	@Override
	public void evict(UUID bookingId) {
		try {
			redis.delete(key(bookingId));
		} catch (RuntimeException e) {
			log.debug("Redis cache evict failed for booking {}: {}", bookingId, e.getMessage());
		}
	}

	private static String key(UUID bookingId) {
		return KEY_PREFIX + bookingId;
	}
}
