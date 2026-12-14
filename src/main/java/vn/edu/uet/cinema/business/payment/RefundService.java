package vn.edu.uet.cinema.business.payment;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Framework-free orchestration for asynchronous full-refund execution with lease recovery and query-before-retry.
 * External HTTP calls to {@link PaymentGateway} happen strictly outside database transactions.
 */
public class RefundService {

	private static final Duration MAX_BACKOFF = Duration.ofMinutes(15);

	private final RefundTransactionPort transactions;
	private final PaymentGateway gateway;
	private final Duration leaseDuration;
	private final int maxAttempts;
	private final Duration baseBackoff;

	public RefundService(
		RefundTransactionPort transactions,
		PaymentGateway gateway,
		Duration leaseDuration,
		int maxAttempts,
		Duration baseBackoff
	) {
		this.transactions = Objects.requireNonNull(transactions, "transactions is required");
		this.gateway = Objects.requireNonNull(gateway, "gateway is required");
		this.leaseDuration = Objects.requireNonNull(leaseDuration, "leaseDuration is required");
		if (maxAttempts < 1) {
			throw new IllegalArgumentException("maxAttempts must be at least 1");
		}
		this.maxAttempts = maxAttempts;
		this.baseBackoff = Objects.requireNonNull(baseBackoff, "baseBackoff is required");
	}

	public int processPendingBatch(int batchSize, Instant now) {
		List<ClaimedRefund> claimedBatch = transactions.claimNextBatch(gateway.providerCode(), batchSize, leaseDuration, now);
		for (ClaimedRefund claimed : claimedBatch) {
			processSingle(claimed, now);
		}
		return claimedBatch.size();
	}

	private void processSingle(ClaimedRefund claimed, Instant now) {
		RefundRequest refund = claimed.refund();
		if (refund.leaseToken() == null) {
			return;
		}
		if (!gateway.providerCode().equalsIgnoreCase(refund.provider())) {
			transactions.markFailed(refund.id(), refund.leaseToken(),
				"Provider mismatch: expected " + gateway.providerCode() + " but was " + refund.provider(), now);
			return;
		}

		RefundCommand command = new RefundCommand(
			refund.id(),
			refund.idempotencyKey(),
			claimed.merchantReference(),
			claimed.providerTransactionId(),
			refund.amount(),
			refund.currency(),
			refund.reason(),
			claimed.providerReference());

		// Query before retry if this request was previously attempted or has a providerRefundId (BT-08).
		if (refund.attemptCount() > 1 || refund.providerRefundId() != null) {
			try {
				RefundGatewayResult queried = gateway.queryRefund(command, refund.providerRefundId());
				if (queried.normalizedStatus() == RefundStatus.SUCCEEDED) {
					transactions.markSucceeded(refund.id(), refund.leaseToken(), queried.providerRefundId(), now);
					return;
				}
				if (queried.normalizedStatus() == RefundStatus.PROCESSING || queried.normalizedStatus() == RefundStatus.REQUESTED) {
					scheduleNextCheck(refund, queried.providerRefundId(),
						formatError(queried.rawCode(), queried.rawMessage()), now);
					return;
				}
				if (queried.normalizedStatus() == RefundStatus.FAILED && !queried.retryable()) {
					transactions.markFailed(refund.id(), refund.leaseToken(),
						formatError(queried.rawCode(), queried.rawMessage()), now);
					return;
				}
				// A retryable lookup miss permits another submission only if no refund ID was ever recorded.
				if (refund.providerRefundId() != null) {
					scheduleNextCheck(refund, refund.providerRefundId(), formatError(queried.rawCode(), queried.rawMessage()), now);
					return;
				}
			} catch (PaymentGatewayException e) {
				if (isTerminalGatewayError(e.errorType())) {
					transactions.markFailed(refund.id(), refund.leaseToken(),
						formatError(e.errorCode(), e.getMessage()), now);
					return;
				}
				scheduleRetryOrFail(refund, refund.providerRefundId(), formatError(e.errorCode(), e.getMessage()), now);
				return;
			} catch (RuntimeException e) {
				scheduleRetryOrFail(refund, refund.providerRefundId(), e.getMessage(), now);
				return;
			}
		}

		try {
			RefundGatewayResult result = gateway.requestRefund(command);
			switch (result.normalizedStatus()) {
				case SUCCEEDED -> transactions.markSucceeded(
					refund.id(), refund.leaseToken(), result.providerRefundId(), now);
				case PROCESSING, REQUESTED -> scheduleNextCheck(
					refund, result.providerRefundId(), formatError(result.rawCode(), result.rawMessage()), now);
				case FAILED -> {
					if (result.retryable()) {
						scheduleRetryOrFail(refund, result.providerRefundId(),
							formatError(result.rawCode(), result.rawMessage()), now);
					} else {
						transactions.markFailed(refund.id(), refund.leaseToken(),
							formatError(result.rawCode(), result.rawMessage()), now);
					}
				}
			}
		} catch (PaymentGatewayException e) {
			if (isTerminalGatewayError(e.errorType())) {
				transactions.markFailed(refund.id(), refund.leaseToken(),
					formatError(e.errorCode(), e.getMessage()), now);
			} else {
				scheduleRetryOrFail(refund, refund.providerRefundId(),
					formatError(e.errorCode(), e.getMessage()), now);
			}
		} catch (RuntimeException e) {
			scheduleRetryOrFail(refund, refund.providerRefundId(), e.getMessage(), now);
		}
	}

	private void scheduleRetryOrFail(RefundRequest refund, String providerRefundId, String error, Instant now) {
		if (providerRefundId == null && refund.attemptCount() >= maxAttempts) {
			transactions.markFailed(refund.id(), refund.leaseToken(), error, now);
			return;
		}
		scheduleNextCheck(refund, providerRefundId, error, now);
	}

	// An accepted refund can stay pending beyond the retry limit. Keep polling its ID with capped backoff.
	private void scheduleNextCheck(RefundRequest refund, String providerRefundId, String error, Instant now) {
		int shift = Math.min(Math.max(refund.attemptCount() - 1, 0), 10);
		Duration delay = baseBackoff.multipliedBy(1L << shift);
		if (delay.compareTo(MAX_BACKOFF) > 0) {
			delay = MAX_BACKOFF;
		}
		transactions.markRetryLater(refund.id(), refund.leaseToken(), now.plus(delay), providerRefundId, error, now);
	}

	private static boolean isTerminalGatewayError(PaymentGatewayErrorType type) {
		return type == PaymentGatewayErrorType.TERMINAL_FAILURE
			|| type == PaymentGatewayErrorType.INVALID_PAYLOAD
			|| type == PaymentGatewayErrorType.INVALID_SIGNATURE;
	}

	private static String formatError(String code, String message) {
		if (code == null || code.isBlank()) {
			return message == null ? "Unknown refund error" : message;
		}
		return message == null || message.isBlank() ? code : code + ": " + message;
	}
}
