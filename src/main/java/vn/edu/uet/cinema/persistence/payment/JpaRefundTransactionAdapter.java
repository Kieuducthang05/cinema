package vn.edu.uet.cinema.persistence.payment;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;
import vn.edu.uet.cinema.business.payment.ClaimedRefund;
import vn.edu.uet.cinema.business.payment.RefundRequest;
import vn.edu.uet.cinema.business.payment.RefundTransactionPort;
import vn.edu.uet.cinema.persistence.payment.cache.PaymentStatusCache;

/**
 * PostgreSQL persistent job store adapter for {@link RefundRequest} claim/lease and conditional updates.
 */
@Component
class JpaRefundTransactionAdapter implements RefundTransactionPort {

	private final TransactionOperations transaction;
	private final JdbcTemplate jdbc;
	private final RefundRequestEntityRepository refunds;
	private final PaymentAttemptEntityRepository attempts;
	private final PaymentStatusCache cache;

	JpaRefundTransactionAdapter(TransactionOperations transaction, JdbcTemplate jdbc,
		RefundRequestEntityRepository refunds, PaymentAttemptEntityRepository attempts, PaymentStatusCache cache) {
		this.transaction = transaction;
		this.jdbc = jdbc;
		this.refunds = refunds;
		this.attempts = attempts;
		this.cache = cache;
	}

	@Override
	public List<ClaimedRefund> claimNextBatch(String provider, int batchSize, Duration leaseDuration, Instant now) {
		Instant truncatedNow = now.truncatedTo(ChronoUnit.MICROS);
		Instant leaseExpiresAt = truncatedNow.plus(leaseDuration).truncatedTo(ChronoUnit.MICROS);
		Timestamp nowTs = Timestamp.from(truncatedNow);
		Timestamp leaseTs = Timestamp.from(leaseExpiresAt);

		return transaction.execute(status -> {
			List<Map<String, Object>> claimedIds = jdbc.queryForList("""
				with claimed as (
					select id from refund_request
					where provider = ? and ((status = 'REQUESTED' and next_attempt_at <= ?)
					   or (status = 'PROCESSING' and lease_expires_at <= ?))
					order by next_attempt_at asc, created_at asc
					for update skip locked
					limit ?
				)
				update refund_request rr
				set status = 'PROCESSING',
				    attempt_count = rr.attempt_count + 1,
				    lease_token = gen_random_uuid(),
				    lease_expires_at = ?,
				    updated_at = ?
				from claimed
				where rr.id = claimed.id
				returning rr.id
				""", provider, nowTs, nowTs, batchSize, leaseTs, nowTs);

			List<ClaimedRefund> result = new ArrayList<>(claimedIds.size());
			for (Map<String, Object> row : claimedIds) {
				UUID refundId = (UUID) row.get("id");
				RefundRequest refund = refunds.findById(refundId).orElseThrow().toDomain();
				var attempt = attempts.findById(refund.paymentAttemptId()).orElseThrow().toDomain();
				result.add(new ClaimedRefund(refund, attempt.merchantReference(),
					attempt.providerTransactionId(), attempt.providerReference()));
			}
			return result;
		});
	}

	@Override
	public boolean markSucceeded(UUID refundId, UUID leaseToken, String providerRefundId, Instant now) {
		Timestamp nowTs = Timestamp.from(now.truncatedTo(ChronoUnit.MICROS));
		boolean updated = Boolean.TRUE.equals(transaction.execute(status -> jdbc.update("""
			update refund_request
			set status = 'SUCCEEDED',
			    provider_refund_id = coalesce(?, provider_refund_id),
			    lease_token = null,
			    lease_expires_at = null,
			    last_error = null,
			    updated_at = ?
			where id = ? and status = 'PROCESSING' and lease_token = ?
			""", providerRefundId, nowTs, refundId, leaseToken) == 1));
		if (updated) {
			evictBookingCache(refundId);
		}
		return updated;
	}

	@Override
	public boolean markRetryLater(UUID refundId, UUID leaseToken, Instant nextAttemptAt, String providerRefundId,
		String lastError, Instant now) {
		Timestamp nowTs = Timestamp.from(now.truncatedTo(ChronoUnit.MICROS));
		Timestamp nextTs = Timestamp.from(nextAttemptAt.truncatedTo(ChronoUnit.MICROS));
		boolean updated = Boolean.TRUE.equals(transaction.execute(status -> jdbc.update("""
			update refund_request
			set status = 'REQUESTED',
			    next_attempt_at = ?,
			    provider_refund_id = coalesce(?, provider_refund_id),
			    lease_token = null,
			    lease_expires_at = null,
			    last_error = ?,
			    updated_at = ?
			where id = ? and status = 'PROCESSING' and lease_token = ?
			""", nextTs, providerRefundId, lastError, nowTs, refundId, leaseToken) == 1));
		if (updated) {
			evictBookingCache(refundId);
		}
		return updated;
	}

	@Override
	public boolean markFailed(UUID refundId, UUID leaseToken, String lastError, Instant now) {
		Timestamp nowTs = Timestamp.from(now.truncatedTo(ChronoUnit.MICROS));
		boolean updated = Boolean.TRUE.equals(transaction.execute(status -> jdbc.update("""
			update refund_request
			set status = 'FAILED',
			    lease_token = null,
			    lease_expires_at = null,
			    last_error = ?,
			    updated_at = ?
			where id = ? and status = 'PROCESSING' and lease_token = ?
			""", lastError, nowTs, refundId, leaseToken) == 1));
		if (updated) {
			evictBookingCache(refundId);
		}
		return updated;
	}

	private void evictBookingCache(UUID refundId) {
		refunds.findById(refundId).ifPresent(entity -> cache.evict(entity.toDomain().bookingId()));
	}
}
