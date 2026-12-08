package vn.edu.uet.cinema.persistence.payment.gateway;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.payment.CheckoutSession;
import vn.edu.uet.cinema.business.payment.CreateCheckoutCommand;
import vn.edu.uet.cinema.business.payment.InvalidWebhookSignatureException;
import vn.edu.uet.cinema.business.payment.PaymentGateway;
import vn.edu.uet.cinema.business.payment.PaymentGatewayErrorType;
import vn.edu.uet.cinema.business.payment.PaymentGatewayException;
import vn.edu.uet.cinema.business.payment.PaymentStatus;
import vn.edu.uet.cinema.business.payment.ProviderPaymentStatus;
import vn.edu.uet.cinema.business.payment.RawWebhookRequest;
import vn.edu.uet.cinema.business.payment.RefundCommand;
import vn.edu.uet.cinema.business.payment.RefundGatewayResult;
import vn.edu.uet.cinema.business.payment.RefundStatus;
import vn.edu.uet.cinema.business.payment.VerifiedPaymentNotification;

/**
 * Deterministic in-memory {@link PaymentGateway} for local development, demos, and automated tests (BT-01..BT-08).
 * Supports HMAC-SHA256 webhook signature verification and fault injection without network I/O.
 */
public class FakePaymentAdapter implements PaymentGateway {

	public static final String PROVIDER_CODE = "fake";
	public static final String SIGNATURE_HEADER = "X-Fake-Signature";

	public enum CheckoutBehavior {
		NORMAL,
		TIMEOUT_AFTER_PROVIDER_ACCEPTED,
		TERMINAL_REJECT
	}

	public enum RefundBehavior {
		SUCCEEDED,
		PROCESSING,
		TIMEOUT_AFTER_PROVIDER_REFUNDED,
		RETRYABLE_ERROR,
		TERMINAL_ERROR
	}

	private final Clock clock;
	private final String webhookSecret;
	private final String checkoutBaseUrl;
	private final ObjectMapper objectMapper;

	private final Map<String, FakePaymentRecord> paymentsByMerchantRef = new ConcurrentHashMap<>();
	private final Map<String, FakeRefundRecord> refundsByIdempotencyKey = new ConcurrentHashMap<>();
	private final Map<String, CheckoutBehavior> checkoutBehaviors = new ConcurrentHashMap<>();
	private final Map<String, RefundBehavior> refundBehaviors = new ConcurrentHashMap<>();
	private final AtomicReference<CheckoutBehavior> nextCheckoutBehavior = new AtomicReference<>();

	public FakePaymentAdapter(Clock clock, String webhookSecret, String checkoutBaseUrl, ObjectMapper objectMapper) {
		this.clock = Objects.requireNonNull(clock, "clock is required");
		if (webhookSecret == null || webhookSecret.isBlank()) {
			throw new IllegalArgumentException("webhookSecret must not be blank");
		}
		if (checkoutBaseUrl == null || checkoutBaseUrl.isBlank()) {
			throw new IllegalArgumentException("checkoutBaseUrl must not be blank");
		}
		this.webhookSecret = webhookSecret;
		this.checkoutBaseUrl = checkoutBaseUrl.endsWith("/")
			? checkoutBaseUrl.substring(0, checkoutBaseUrl.length() - 1)
			: checkoutBaseUrl;
		this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper is required");
	}

	@Override
	public String providerCode() {
		return PROVIDER_CODE;
	}

	@Override
	public CheckoutSession createCheckout(CreateCheckoutCommand command) {
		Objects.requireNonNull(command, "command is required");
		CheckoutBehavior behavior = checkoutBehaviors.get(command.merchantReference());
		if (behavior == null) {
			behavior = nextCheckoutBehavior.getAndSet(null);
		}
		if (behavior == null) {
			behavior = CheckoutBehavior.NORMAL;
		}
		if (behavior == CheckoutBehavior.TERMINAL_REJECT) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.TERMINAL_FAILURE, "FAKE_REJECTED",
				"Simulated terminal checkout rejection for " + command.merchantReference());
		}

		FakePaymentRecord record = paymentsByMerchantRef.computeIfAbsent(command.merchantReference(), ref ->
			new FakePaymentRecord(
				ref,
				"fake_ref_" + UUID.nameUUIDFromBytes(ref.getBytes(StandardCharsets.UTF_8)),
				null,
				PaymentStatus.PENDING,
				command.amount(),
				command.currency(),
				checkoutBaseUrl + "/" + ref,
				command.expiresAt(),
				null));

		if (behavior == CheckoutBehavior.TIMEOUT_AFTER_PROVIDER_ACCEPTED) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.TIMEOUT_UNKNOWN, "FAKE_TIMEOUT",
				"Simulated response timeout after provider accepted checkout " + command.merchantReference());
		}

		return new CheckoutSession(PROVIDER_CODE, record.merchantReference(), record.providerReference(),
			record.checkoutUrl(), record.checkoutExpiresAt());
	}

	@Override
	public ProviderPaymentStatus queryPayment(String merchantReference, String providerReference) {
		FakePaymentRecord record = paymentsByMerchantRef.get(merchantReference);
		if (record == null) {
			return new ProviderPaymentStatus(PROVIDER_CODE, merchantReference, providerReference, null,
				PaymentStatus.FAILED, 0L, "VND", null, "FAKE_NOT_FOUND", "Payment not found at fake provider");
		}
		return new ProviderPaymentStatus(PROVIDER_CODE, record.merchantReference(), record.providerReference(),
			record.providerTransactionId(), record.status(), record.amount(), record.currency(),
			record.providerPaidAt(), "00", "OK");
	}

	@Override
	public VerifiedPaymentNotification verifyAndParseWebhook(RawWebhookRequest request) {
		Objects.requireNonNull(request, "request is required");
		String signature = request.header(SIGNATURE_HEADER);
		if (signature == null || signature.isBlank()) {
			throw new InvalidWebhookSignatureException("Missing " + SIGNATURE_HEADER + " header");
		}
		String expected = signWebhookPayload(request.rawBody());
		if (!MessageDigest.isEqual(
			expected.getBytes(StandardCharsets.UTF_8),
			signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8))) {
			throw new InvalidWebhookSignatureException("Invalid webhook signature");
		}

		JsonNode root;
		try {
			root = objectMapper.readTree(request.rawBody());
		} catch (JacksonException e) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.INVALID_PAYLOAD, "FAKE_INVALID_JSON",
				"Invalid webhook JSON payload", e);
		}

		String eventId = textOrThrow(root, "eventId");
		String merchantReference = textOrThrow(root, "merchantReference");
		String providerReference = nullableText(root, "providerReference");
		String providerTransactionId = nullableText(root, "providerTransactionId");
		PaymentStatus status = parseStatus(textOrThrow(root, "status"));
		long amount = longOrThrow(root, "amount");
		String currency = textOrThrow(root, "currency");
		String occurredAtRaw = nullableText(root, "occurredAt");
		Instant occurredAt = occurredAtRaw != null ? Instant.parse(occurredAtRaw) : clock.instant();

		String sanitized = sanitizePayload(eventId, merchantReference, providerTransactionId, status, amount, currency,
			occurredAt);
		return new VerifiedPaymentNotification(PROVIDER_CODE, eventId, merchantReference, providerReference,
			providerTransactionId, status, amount, currency, occurredAt, sanitized);
	}

	@Override
	public RefundGatewayResult requestRefund(RefundCommand command) {
		Objects.requireNonNull(command, "command is required");
		RefundBehavior behavior = refundBehaviors.getOrDefault(command.idempotencyKey(), RefundBehavior.SUCCEEDED);

		if (behavior == RefundBehavior.RETRYABLE_ERROR) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.RETRYABLE_FAILURE, "FAKE_TEMP_UNAVAILABLE",
				"Simulated retryable refund failure for " + command.idempotencyKey());
		}
		if (behavior == RefundBehavior.TERMINAL_ERROR) {
			return new RefundGatewayResult(RefundStatus.FAILED, null, false, "FAKE_REFUND_REJECTED",
				"Simulated terminal refund failure");
		}

		RefundStatus targetStatus = behavior == RefundBehavior.PROCESSING ? RefundStatus.PROCESSING
			: RefundStatus.SUCCEEDED;
		FakeRefundRecord record = refundsByIdempotencyKey.computeIfAbsent(command.idempotencyKey(), key ->
			new FakeRefundRecord(
				key,
				"fake_refund_" + UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)),
				command.providerTransactionId(),
				command.amount(),
				command.currency(),
				targetStatus));

		if (behavior == RefundBehavior.TIMEOUT_AFTER_PROVIDER_REFUNDED) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.TIMEOUT_UNKNOWN, "FAKE_REFUND_TIMEOUT",
				"Simulated timeout after provider accepted refund " + command.idempotencyKey());
		}

		return new RefundGatewayResult(record.status(), record.providerRefundId(), false, "00", "OK");
	}

	@Override
	public RefundGatewayResult queryRefund(String refundIdempotencyKey, String providerRefundId,
		String providerTransactionId) {
		FakeRefundRecord record = refundsByIdempotencyKey.get(refundIdempotencyKey);
		if (record == null) {
			return new RefundGatewayResult(RefundStatus.FAILED, providerRefundId, true, "FAKE_REFUND_NOT_FOUND",
				"Refund not found at fake provider");
		}
		return new RefundGatewayResult(record.status(), record.providerRefundId(), false, "00", "OK");
	}

	// --- Test / Demo helpers ---

	public String signWebhookPayload(byte[] rawBody) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return HexFormat.of().formatHex(mac.doFinal(rawBody));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", e);
		}
	}

	public void setCheckoutBehavior(String merchantReference, CheckoutBehavior behavior) {
		checkoutBehaviors.put(merchantReference, behavior);
	}

	public void setNextCheckoutBehavior(CheckoutBehavior behavior) {
		nextCheckoutBehavior.set(behavior);
	}

	public void setRefundBehavior(String refundIdempotencyKey, RefundBehavior behavior) {
		refundBehaviors.put(refundIdempotencyKey, behavior);
	}

	public void simulateProviderPaymentStatus(String merchantReference, PaymentStatus status,
		String providerTransactionId) {
		paymentsByMerchantRef.computeIfPresent(merchantReference, (ref, existing) -> new FakePaymentRecord(
			existing.merchantReference(),
			existing.providerReference(),
			providerTransactionId,
			status,
			existing.amount(),
			existing.currency(),
			existing.checkoutUrl(),
			existing.checkoutExpiresAt(),
			status == PaymentStatus.SUCCEEDED ? clock.instant() : existing.providerPaidAt()));
	}

	public int createdRefundCount() {
		return refundsByIdempotencyKey.size();
	}

	public void reset() {
		paymentsByMerchantRef.clear();
		refundsByIdempotencyKey.clear();
		checkoutBehaviors.clear();
		refundBehaviors.clear();
		nextCheckoutBehavior.set(null);
	}

	private String sanitizePayload(String eventId, String merchantReference, String providerTransactionId,
		PaymentStatus status, long amount, String currency, Instant occurredAt) {
		Map<String, Object> safe = new LinkedHashMap<>();
		safe.put("eventId", eventId);
		safe.put("merchantReference", merchantReference);
		if (providerTransactionId != null) {
			safe.put("providerTransactionId", providerTransactionId);
		}
		safe.put("status", status.name());
		safe.put("amount", amount);
		safe.put("currency", currency);
		safe.put("occurredAt", occurredAt.toString());
		return objectMapper.writeValueAsString(safe);
	}

	private static String textOrThrow(JsonNode root, String field) {
		JsonNode node = root.get(field);
		if (node == null || !node.isString() || node.asString().isBlank()) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.INVALID_PAYLOAD, "FAKE_MISSING_FIELD",
				"Missing or blank field: " + field);
		}
		return node.asString();
	}

	private static String nullableText(JsonNode root, String field) {
		JsonNode node = root.get(field);
		if (node == null || node.isNull()) {
			return null;
		}
		return node.asString();
	}

	private static long longOrThrow(JsonNode root, String field) {
		JsonNode node = root.get(field);
		if (node == null || !node.isNumber()) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.INVALID_PAYLOAD, "FAKE_INVALID_AMOUNT",
				"Missing or non-numeric field: " + field);
		}
		return node.asLong();
	}

	private static PaymentStatus parseStatus(String raw) {
		try {
			return PaymentStatus.valueOf(raw.trim().toUpperCase());
		} catch (IllegalArgumentException e) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.INVALID_PAYLOAD, "FAKE_INVALID_STATUS",
				"Unsupported status: " + raw, e);
		}
	}

	private record FakePaymentRecord(
		String merchantReference,
		String providerReference,
		String providerTransactionId,
		PaymentStatus status,
		long amount,
		String currency,
		String checkoutUrl,
		Instant checkoutExpiresAt,
		Instant providerPaidAt
	) {
	}

	private record FakeRefundRecord(
		String idempotencyKey,
		String providerRefundId,
		String providerTransactionId,
		long amount,
		String currency,
		RefundStatus status
	) {
	}
}
