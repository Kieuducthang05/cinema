package vn.edu.uet.cinema.persistence.payment.worker;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.edu.uet.cinema.business.payment.RefundService;

/**
 * Periodically claims and executes pending or lease-expired refund requests.
 */
@Component
@ConditionalOnProperty(name = "app.payment.workers.enabled", havingValue = "true", matchIfMissing = true)
class RefundWorker {

	private static final Logger log = LoggerFactory.getLogger(RefundWorker.class);
	private static final int BATCH_SIZE = 20;

	private final RefundService refunds;
	private final Clock clock;

	RefundWorker(RefundService refunds, Clock clock) {
		this.refunds = refunds;
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "${app.payment.refund.worker-interval:PT15S}")
	void processRefunds() {
		int processed = refunds.processPendingBatch(BATCH_SIZE, clock.instant());
		if (processed > 0) {
			log.info("Processed {} refund request(s)", processed);
		}
	}
}
