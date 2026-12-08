package vn.edu.uet.cinema.persistence.payment.cache;

import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import vn.edu.uet.cinema.business.payment.PaymentSummary;

@Component
@ConditionalOnProperty(name = "app.payment.redis.enabled", havingValue = "false", matchIfMissing = true)
class NoOpPaymentStatusCache implements PaymentStatusCache {

	@Override
	public Optional<PaymentSummary> get(UUID bookingId) {
		return Optional.empty();
	}

	@Override
	public void put(UUID bookingId, PaymentSummary summary) {
		// No-op when Redis is disabled
	}

	@Override
	public void evict(UUID bookingId) {
		// No-op when Redis is disabled
	}
}
