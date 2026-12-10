package vn.edu.uet.cinema.persistence.payment;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.uet.cinema.business.payment.PaymentEvent;
import vn.edu.uet.cinema.business.payment.PaymentEventRepository;

@Repository
class JpaPaymentEventRepository implements PaymentEventRepository {

	private final PaymentEventEntityRepository jpa;

	JpaPaymentEventRepository(PaymentEventEntityRepository jpa) {
		this.jpa = jpa;
	}

	@Override
	@Transactional
	public boolean insertIfAbsent(PaymentEvent event) {
		return jpa.insertIfAbsent(
			event.id(),
			event.provider(),
			event.eventId(),
			event.paymentAttemptId(),
			event.merchantReference(),
			event.providerTransactionId(),
			event.normalizedStatus().name(),
			event.processingOutcome().name(),
			event.sanitizedPayload(),
			truncateMicros(event.receivedAt()),
			truncateMicros(event.processedAt())
		) == 1;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<PaymentEvent> findByProviderAndEventId(String provider, String eventId) {
		return jpa.findByProviderAndEventId(provider, eventId).map(PaymentEventEntity::toDomain);
	}

	private static Instant truncateMicros(Instant value) {
		return value == null ? null : value.truncatedTo(ChronoUnit.MICROS);
	}
}
