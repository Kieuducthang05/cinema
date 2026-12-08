package vn.edu.uet.cinema.persistence.payment.gateway;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.payment.InvalidWebhookSignatureException;
import vn.edu.uet.cinema.business.payment.PaymentGateway;
import vn.edu.uet.cinema.business.payment.PaymentGatewayErrorType;
import vn.edu.uet.cinema.business.payment.PaymentGatewayException;
import vn.edu.uet.cinema.business.payment.PaymentStatus;

/**
 * Shared abstraction for {@link PaymentGateway} adapters (HMAC-SHA256 signing/verification, JSON parsing,
 * payload sanitization, and URL normalization).
 */
public abstract class AbstractPaymentGatewayAdapter implements PaymentGateway {

	protected final ObjectMapper objectMapper;

	protected AbstractPaymentGatewayAdapter(ObjectMapper objectMapper) {
		this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper is required");
	}

	protected static String normalizeBaseUrl(String baseUrl, String fieldName) {
		if (baseUrl == null || baseUrl.isBlank()) {
			throw new IllegalArgumentException(fieldName + " must not be blank");
		}
		return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
	}

	protected static String computeHmacSha256Hex(byte[] payload, String secret) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return HexFormat.of().formatHex(mac.doFinal(payload));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", e);
		}
	}

	protected static void verifyHmacSha256(byte[] rawBody, String providedSignature, String secret, String headerName) {
		if (providedSignature == null || providedSignature.isBlank()) {
			throw new InvalidWebhookSignatureException("Missing " + headerName + " header");
		}
		String expected = computeHmacSha256Hex(rawBody, secret);
		if (!MessageDigest.isEqual(
			expected.getBytes(StandardCharsets.UTF_8),
			providedSignature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8))) {
			throw new InvalidWebhookSignatureException("Invalid webhook signature");
		}
	}

	protected JsonNode readJson(byte[] rawBody, String errorCode) {
		try {
			return objectMapper.readTree(rawBody);
		} catch (JacksonException e) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.INVALID_PAYLOAD, errorCode,
				"Invalid webhook JSON payload", e);
		}
	}

	protected String sanitizePayload(String eventId, String merchantReference, String providerTransactionId,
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

	protected static String requiredText(JsonNode root, String field, String errorCode) {
		JsonNode node = root.get(field);
		if (node == null || !node.isString() || node.asString().isBlank()) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.INVALID_PAYLOAD, errorCode,
				"Missing or blank field: " + field);
		}
		return node.asString();
	}

	protected static String nullableText(JsonNode root, String field) {
		JsonNode node = root.get(field);
		if (node == null || node.isNull()) {
			return null;
		}
		return node.asString();
	}

	protected static long requiredLong(JsonNode root, String field, String errorCode) {
		JsonNode node = root.get(field);
		if (node == null || !node.isNumber()) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.INVALID_PAYLOAD, errorCode,
				"Missing or non-numeric field: " + field);
		}
		return node.asLong();
	}
}
