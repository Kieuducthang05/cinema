package vn.edu.uet.cinema.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.edu.uet.cinema.business.auditorium.AuditoriumRepository;
import vn.edu.uet.cinema.persistence.auditorium.CachedSeatLayoutReader;

@Configuration(proxyBeanMethods = false)
class SeatLayoutCacheConfig {

	@Bean
	CachedSeatLayoutReader seatLayoutReader(AuditoriumRepository auditoriums,
		@Value("${app.seat-layout-cache.ttl}") Duration ttl,
		@Value("${app.seat-layout-cache.maximum-size}") long maximumSize) {
		if (ttl.isZero() || ttl.isNegative() || maximumSize < 1) {
			throw new IllegalArgumentException("Seat layout cache TTL and maximum size must be positive");
		}
		return new CachedSeatLayoutReader(auditoriums, Caffeine.newBuilder()
			.maximumSize(maximumSize).expireAfterWrite(ttl).build());
	}
}
