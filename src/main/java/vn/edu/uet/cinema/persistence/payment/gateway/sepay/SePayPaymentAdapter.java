package vn.edu.uet.cinema.persistence.payment.gateway.sepay;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.payment.CheckoutSession;
import vn.edu.uet.cinema.business.payment.CreateCheckoutCommand;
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
import vn.edu.uet.cinema.persistence.payment.gateway.AbstractPaymentGatewayAdapter;

/**
 * SePay Payment Gateway Sandbox {@link PaymentGateway} implementation using Spring {@link RestClient} and
 * HMAC-SHA256 signatures.
 */
public class SePayPaymentAdapter extends AbstractPaymentGatewayAdapter {

	public static final String PROVIDER_CODE = "sepay";
	public static final String SIGNATURE_HEADER = "X-Sepay-Signature";
	public static final String MERCHANT_HEADER = "X-Merchant-Id";

	private final Clock clock;
	private final String merchantId;
	private final String secretKey;
	private final RestClient restClient;

	public SePayPaymentAdapter(
		Clock clock,
		String merchantId,
		String secretKey,
		RestClient restClient,
		ObjectMapper objectMapper
	) {
		super(objectMapper);
		this.clock = Objects.requireNonNull(clock, "clock is required");
		if (merchantId == null || merchantId.isBlank()) {
			throw new IllegalArgumentException("merchantId must not be blank");
		}
		if (secretKey == null || secretKey.isBlank()) {
			throw new IllegalArgumentException("secretKey must not be blank");
		}
		this.merchantId = merchantId;
		this.secretKey = secretKey;
		this.restClient = Objects.requireNonNull(restClient, "restClient is required");
	}

	@Override
	public String providerCode() {
		return PROVIDER_CODE;
	}

	@Override
	public CheckoutSession createCheckout(CreateCheckoutCommand command) {
		Objects.requireNonNull(command, "command is required");
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("merchantId", merchantId);
		body.put("orderInvoiceNumber", command.merchantReference());
		body.put("orderAmount", command.amount());
		body.put("currency", command.currency());
		body.put("orderDescription", command.description());
		body.put("successUrl", command.returnUrl());
		body.put("errorUrl", command.returnUrl());
		body.put("cancelUrl", command.returnUrl());
		body.put("ipnUrl", command.webhookUrl());

		byte[] jsonBytes = objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
		String signature = computeHmacSha256Hex(jsonBytes, secretKey);

		try {
			String responseBody = restClient.post()
				.uri("/v1/checkout/init")
				.contentType(MediaType.APPLICATION_JSON)
				.header(MERCHANT_HEADER, merchantId)
				.header(SIGNATURE_HEADER, signature)
				.body(jsonBytes)
				.retrieve()
				.body(String.class);

			JsonNode root = readJson(responseBody == null ? new byte[0] : responseBody.getBytes(StandardCharsets.UTF_8),
				"SEPAY_INVALID_RESPONSE");
			String checkoutUrl = requiredText(root, "checkoutUrl", "SEPAY_MISSING_CHECKOUT_URL");
			String providerRef = nullableText(root, "orderId");
			String expiresRaw = nullableText(root, "expiresAt");
			Instant expiresAt = expiresRaw != null ? Instant.parse(expiresRaw) : command.expiresAt();
			return new CheckoutSession(PROVIDER_CODE, command.merchantReference(), providerRef, checkoutUrl, expiresAt);
		} catch (ResourceAccessException e) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.TIMEOUT_UNKNOWN, "SEPAY_TIMEOUT",
				"Timeout calling SePay checkout API", e);
		} catch (RestClientResponseException e) {
			if (e.getStatusCode().is4xxClientError()) {
				throw new PaymentGatewayException(PaymentGatewayErrorType.TERMINAL_FAILURE,
					"SEPAY_HTTP_" + e.getStatusCode().value(), e.getMessage(), e);
			}
			throw new PaymentGatewayException(PaymentGatewayErrorType.RETRYABLE_FAILURE,
				"SEPAY_HTTP_" + e.getStatusCode().value(), e.getMessage(), e);
		}
	}

	@Override
	public ProviderPaymentStatus queryPayment(String merchantReference, String providerReference) {
		try {
			String responseBody = restClient.get()
				.uri("/v1/orders/{merchantReference}", merchantReference)
				.header(MERCHANT_HEADER, merchantId)
				.retrieve()
				.body(String.class);

			JsonNode root = readJson(responseBody == null ? new byte[0] : responseBody.getBytes(StandardCharsets.UTF_8),
				"SEPAY_INVALID_RESPONSE");
			PaymentStatus status = mapPaymentStatus(requiredText(root, "status", "SEPAY_MISSING_STATUS"));
			String resolvedRef = nullableText(root, "orderId");
			String txId = nullableText(root, "transactionId");
			long amount = root.hasNonNull("orderAmount") ? root.get("orderAmount").asLong() : 0L;
			String currency = nullableText(root, "currency") != null ? nullableText(root, "currency") : "VND";
			String paidAtRaw = nullableText(root, "paidAt");
			Instant paidAt = paidAtRaw != null ? Instant.parse(paidAtRaw) : null;
			return new ProviderPaymentStatus(PROVIDER_CODE, merchantReference,
				resolvedRef != null ? resolvedRef : providerReference, txId, status, amount, currency,
				paidAt, "00", "OK");
		} catch (ResourceAccessException e) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.TIMEOUT_UNKNOWN, "SEPAY_QUERY_TIMEOUT",
				"Timeout querying SePay order", e);
		} catch (RestClientResponseException e) {
			if (e.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
				return new ProviderPaymentStatus(PROVIDER_CODE, merchantReference, providerReference, null,
					PaymentStatus.UNKNOWN, 0L, "VND", null, "SEPAY_NOT_FOUND", "Order not found at SePay");
			}
			throw new PaymentGatewayException(PaymentGatewayErrorType.RETRYABLE_FAILURE,
				"SEPAY_HTTP_" + e.getStatusCode().value(), e.getMessage(), e);
		}
	}

	@Override
	public VerifiedPaymentNotification verifyAndParseWebhook(RawWebhookRequest request) {
		Objects.requireNonNull(request, "request is required");
		verifyHmacSha256(request.rawBody(), request.header(SIGNATURE_HEADER), secretKey, SIGNATURE_HEADER);

		JsonNode root = readJson(request.rawBody(), "SEPAY_INVALID_JSON");
		String eventId = requiredText(root, "eventId", "SEPAY_MISSING_FIELD");
		String merchantReference = requiredText(root, "orderInvoiceNumber", "SEPAY_MISSING_FIELD");
		String providerReference = nullableText(root, "orderId");
		String providerTransactionId = nullableText(root, "transactionId");
		PaymentStatus status = mapPaymentStatus(requiredText(root, "status", "SEPAY_MISSING_FIELD"));
		long amount = requiredLong(root, "orderAmount", "SEPAY_INVALID_AMOUNT");
		String currency = nullableText(root, "currency") != null ? nullableText(root, "currency") : "VND";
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
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("merchantId", merchantId);
		body.put("orderInvoiceNumber", command.merchantReference());
		body.put("transactionId", command.providerTransactionId());
		body.put("amount", command.amount());
		body.put("currency", command.currency());
		body.put("reason", command.reason().name());

		byte[] jsonBytes = objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
		String signature = computeHmacSha256Hex(jsonBytes, secretKey);

		try {
			String responseBody = restClient.post()
				.uri("/v1/refunds")
				.contentType(MediaType.APPLICATION_JSON)
				.header(MERCHANT_HEADER, merchantId)
				.header(SIGNATURE_HEADER, signature)
				.header("Idempotency-Key", command.idempotencyKey())
				.body(jsonBytes)
				.retrieve()
				.body(String.class);

			return parseRefundResponse(responseBody);
		} catch (ResourceAccessException e) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.TIMEOUT_UNKNOWN, "SEPAY_REFUND_TIMEOUT",
				"Timeout calling SePay refund API", e);
		} catch (RestClientResponseException e) {
			int code = e.getStatusCode().value();
			if (code == HttpStatus.NOT_FOUND.value() || code == HttpStatus.NOT_IMPLEMENTED.value()) {
				return new RefundGatewayResult(RefundStatus.FAILED, null, false, "SEPAY_REFUND_UNSUPPORTED",
					"SePay Sandbox endpoint does not support automated refund API (" + code + ")");
			}
			if (e.getStatusCode().is4xxClientError()) {
				return new RefundGatewayResult(RefundStatus.FAILED, null, false, "SEPAY_HTTP_" + code, e.getMessage());
			}
			throw new PaymentGatewayException(PaymentGatewayErrorType.RETRYABLE_FAILURE, "SEPAY_HTTP_" + code,
				e.getMessage(), e);
		}
	}

	@Override
	public RefundGatewayResult queryRefund(String refundIdempotencyKey, String providerRefundId,
		String providerTransactionId) {
		try {
			String responseBody = restClient.get()
				.uri("/v1/refunds/{idempotencyKey}", refundIdempotencyKey)
				.header(MERCHANT_HEADER, merchantId)
				.retrieve()
				.body(String.class);
			return parseRefundResponse(responseBody);
		} catch (ResourceAccessException e) {
			throw new PaymentGatewayException(PaymentGatewayErrorType.TIMEOUT_UNKNOWN, "SEPAY_REFUND_QUERY_TIMEOUT",
				"Timeout querying SePay refund", e);
		} catch (RestClientResponseException e) {
			int code = e.getStatusCode().value();
			if (code == HttpStatus.NOT_FOUND.value()) {
				return new RefundGatewayResult(RefundStatus.FAILED, providerRefundId, true, "SEPAY_REFUND_NOT_FOUND",
					"Refund not found at SePay");
			}
			if (code == HttpStatus.NOT_IMPLEMENTED.value()) {
				return new RefundGatewayResult(RefundStatus.FAILED, providerRefundId, false, "SEPAY_REFUND_UNSUPPORTED",
					"SePay Sandbox does not support refund query API");
			}
			throw new PaymentGatewayException(PaymentGatewayErrorType.RETRYABLE_FAILURE, "SEPAY_HTTP_" + code,
				e.getMessage(), e);
		}
	}

	private RefundGatewayResult parseRefundResponse(String responseBody) {
		JsonNode root = readJson(responseBody == null ? new byte[0] : responseBody.getBytes(StandardCharsets.UTF_8),
			"SEPAY_INVALID_RESPONSE");
		RefundStatus status = mapRefundStatus(requiredText(root, "status", "SEPAY_MISSING_STATUS"));
		String refundId = nullableText(root, "refundId");
		return new RefundGatewayResult(status, refundId, status == RefundStatus.PROCESSING, "00", "OK");
	}

	private static PaymentStatus mapPaymentStatus(String raw) {
		return switch (raw.trim().toUpperCase()) {
			case "SUCCEEDED", "PAID", "COMPLETED", "SUCCESS" -> PaymentStatus.SUCCEEDED;
			case "PENDING", "PROCESSING", "INIT" -> PaymentStatus.PENDING;
			case "EXPIRED" -> PaymentStatus.EXPIRED;
			case "FAILED", "CANCELLED", "CANCELED" -> PaymentStatus.FAILED;
			default -> throw new PaymentGatewayException(PaymentGatewayErrorType.INVALID_PAYLOAD,
				"SEPAY_INVALID_STATUS", "Unsupported SePay status: " + raw);
		};
	}

	private static RefundStatus mapRefundStatus(String raw) {
		return switch (raw.trim().toUpperCase()) {
			case "SUCCEEDED", "COMPLETED", "SUCCESS" -> RefundStatus.SUCCEEDED;
			case "PROCESSING", "PENDING" -> RefundStatus.PROCESSING;
			case "FAILED", "REJECTED" -> RefundStatus.FAILED;
			default -> RefundStatus.PROCESSING;
		};
	}
}
