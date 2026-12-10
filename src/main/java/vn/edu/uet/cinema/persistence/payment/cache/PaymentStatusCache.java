package vn.edu.uet.cinema.persistence.payment.cache;

import java.util.Optional;
import java.util.UUID;
import vn.edu.uet.cinema.business.payment.PaymentSummary;

/**
 * Optional read-through cache for {@link PaymentSummary} (fail-open, PostgreSQL remains source of truth).
 */
public interface PaymentStatusCache {

	Optional<PaymentSummary> get(UUID bookingId);

	void put(UUID bookingId, PaymentSummary summary);

	void evict(UUID bookingId);
}
