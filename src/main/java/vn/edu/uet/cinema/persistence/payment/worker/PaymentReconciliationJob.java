package vn.edu.uet.cinema.persistence.payment.worker;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.edu.uet.cinema.business.payment.PaymentService;

/**
 * Periodically reconciles stale CREATED/PENDING/UNKNOWN payment attempts with the active gateway.
 */
@Component
@ConditionalOnProperty(name = "app.payment.workers.enabled", havingValue = "true", matchIfMissing = true)
class PaymentReconciliationJob {

	private static final Logger log = LoggerFactory.getLogger(PaymentReconciliationJob.class);
	private static final int BATCH_SIZE = 50;

	private final PaymentService payments;
	private final Clock clock;
	private final Duration staleAfter;

	PaymentReconciliationJob(
		PaymentService payments,
		Clock clock,
		@Value("${app.payment.reconcile-stale-after:PT2M}") Duration staleAfter
	) {
		this.payments = payments;
		this.clock = clock;
		this.staleAfter = staleAfter;
	}

	@Scheduled(fixedDelayString = "${app.payment.reconcile-interval:PT1M}")
	void reconcileStalePayments() {
		Instant staleBefore = clock.instant().minus(staleAfter);
		int count = payments.reconcileStaleAttempts(staleBefore, BATCH_SIZE, clock::instant);
		if (count > 0) {
			log.info("Reconciled {} stale payment attempt(s)", count);
		}
	}
}
