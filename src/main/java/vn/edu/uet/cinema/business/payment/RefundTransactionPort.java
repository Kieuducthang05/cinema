package vn.edu.uet.cinema.business.payment;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Outbound transaction boundary for {@link RefundService} claim/lease and conditional result persistence.
 */
public interface RefundTransactionPort {

	List<ClaimedRefund> claimNextBatch(String provider, int batchSize, Duration leaseDuration, Instant now);

	boolean markSucceeded(UUID refundId, UUID leaseToken, String providerRefundId, Instant now);

	boolean markRetryLater(UUID refundId, UUID leaseToken, Instant nextAttemptAt, String providerRefundId,
		String lastError, Instant now);

	boolean markFailed(UUID refundId, UUID leaseToken, String lastError, Instant now);
}
