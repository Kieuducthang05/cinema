package vn.edu.uet.cinema.business.payment;

import java.util.Optional;

/**
 * Outbound persistence port for deduplicated webhook/IPN inbox events (B2/B4 groundwork).
 */
public interface PaymentEventRepository {

	boolean insertIfAbsent(PaymentEvent event);

	Optional<PaymentEvent> findByProviderAndEventId(String provider, String eventId);
}
