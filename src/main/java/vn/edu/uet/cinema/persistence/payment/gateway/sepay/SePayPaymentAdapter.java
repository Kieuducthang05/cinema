package vn.edu.uet.cinema.persistence.payment.gateway.sepay;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static vn.edu.uet.cinema.persistence.payment.gateway.sepay.SePayClient.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.payment.*;
import vn.edu.uet.cinema.persistence.payment.gateway.AbstractPaymentGatewayAdapter;

/** SePay v2 VietinBank virtual accounts. All amounts are integer VND. */
public final class SePayPaymentAdapter extends AbstractPaymentGatewayAdapter {
	private static final String PROVIDER = "sepay";
	private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");
	private final Clock clock;
	private final String webhookSecret;
	private final SePayClient client;

	public SePayPaymentAdapter(Clock clock, String account, String webhookSecret, RestClient http, ObjectMapper mapper) {
		super(mapper);
		this.clock = clock;
		this.webhookSecret = webhookSecret;
		this.client = new SePayClient(http, uuid(account));
	}

	@Override
	public String providerCode() {
		return PROVIDER;
	}

	private static String code(String reference) {
		require(reference != null && reference.startsWith("CIN-"));
		return "CIN" + uuid(reference.substring(4)).replace("-", "").toUpperCase(Locale.ROOT);
	}

	private static String reference(String code) {
		if (!code.matches("CIN[A-F0-9]{32}")) throw invalid();
		return "CIN-" + new UUID(Long.parseUnsignedLong(code.substring(3, 19), 16),
			Long.parseUnsignedLong(code.substring(19), 16));
	}

	private static Instant instant(String value) {
		return LocalDateTime.parse(value, TIME).atZone(VIETNAM).toInstant();
	}

	@Override
	public CheckoutSession createCheckout(CreateCheckoutCommand command) {
		long duration = Duration.between(clock.instant(), command.expiresAt()).getSeconds();
		if (duration < 1) throw new PaymentGatewayException(PaymentGatewayErrorType.TERMINAL_FAILURE,
			"CHECKOUT_CLOSED", "The hold has expired");
		String code = code(command.merchantReference());
		var order = client.create(code, command.amount(), duration);
		require(code.equals(order.path("order_code").asString("")) && money(order, "amount") == command.amount()
			&& "VietinBank".equals(order.path("bank_name").asString(""))
			&& "Pending".equals(order.path("status").asString("")));
		String number = virtualAccount(order);
		String data = order.path("qr_code").asString("");
		require(data.startsWith("data:image/png;base64,") && data.length() < 512_000);
		String png = data.substring("data:image/png;base64,".length());
		require(png.startsWith("iVBORw0KGgo") && png.length() % 4 == 0 && png.matches("[a-zA-Z0-9+/]+={0,2}"));
		String url = "http://localhost:8080/api/bookings/" + command.bookingId() + "/payment/qr";
		Instant expiry = instant(order.path("expired_at").asString(""));
		return new CheckoutSession(PROVIDER, command.merchantReference(), uuid(order.path("id").asString("")),
			url, expiry.isBefore(command.expiresAt()) ? expiry : command.expiresAt(), number, png);
	}

	private static String virtualAccount(JsonNode va) {
		String number = va.path("va_number").asString("");
		require(number.matches("SBSEPAY[A-Z0-9]{1,43}"));
		return number;
	}

	@Override
	public ProviderPaymentStatus queryPayment(String reference, String orderId) {
		return resolve(reference, orderId, null);
	}

	private ProviderPaymentStatus resolve(String reference, String orderId, JsonNode event) {
		String code = code(reference);
		JsonNode order = client.order(orderId, code);
		String id = uuid(order.path("id").asString(""));
		require((orderId == null || orderId.equals(id)) && code.equals(order.path("order_code").asString(""))
			&& "VietinBank".equals(order.path("bank_name").asString("")) && order.path("va").isArray()
			&& order.path("va").size() == 1);
		var va = order.path("va").get(0);
		long amount = money(order, "amount");
		long paid = money(order, "paid_amount");
		require(amount > 0 && amount == money(va, "amount"));
		String state = order.path("status").asString("");
		String transaction = null;
		Instant paidAt = null;
		PaymentStatus status;
		switch (state) {
			case "Paid" -> {
				require(paid == amount && !order.hasNonNull("refund_status"));
				var credit = client.incoming(code, virtualAccount(va), amount);
				transaction = uuid(credit.path("id").asString(""));
				paidAt = instant(credit.path("transaction_date").asString(""));
				if (event != null) {
					checkEvent(event, "accountNumber", credit, "account_number");
					checkEvent(event, "subAccount", credit, "va");
					checkEvent(event, "referenceCode", credit, "reference_number");
				}
				status = PaymentStatus.SUCCEEDED;
			}
			case "Pending" -> {
				require(paid == 0);
				status = PaymentStatus.PENDING;
			}
			case "Cancelled", "Expired" -> {
				require(paid == 0);
				status = PaymentStatus.EXPIRED;
			}
			default -> status = PaymentStatus.UNKNOWN;
		}
		return new ProviderPaymentStatus(PROVIDER, reference, id, transaction, status, amount, "VND", paidAt,
			state, "SePay VA order", status == PaymentStatus.PENDING ? virtualAccount(va) : null);
	}

	private static void checkEvent(JsonNode event, String name, JsonNode transaction, String field) {
		if (!requiredText(event, name, "SEPAY_INVALID_EVENT").equals(transaction.path(field).asString(""))) {
			throw invalid();
		}
	}

	@Override
	public VerifiedPaymentNotification verifyAndParseWebhook(RawWebhookRequest request,
		Function<String, Optional<PaymentAttempt>> findAttempt) {
		byte[] raw = request.rawBody();
		String time = request.header("X-SePay-Timestamp");
		String sig = request.header("X-SePay-Signature");
		if (time == null || !time.matches("[0-9]{10}") || Math.abs(clock.instant().getEpochSecond() - Long.parseLong(time)) > 300
			|| sig == null || !sig.matches("sha256=[a-fA-F0-9]{64}")) {
			throw new InvalidWebhookSignatureException("Missing, stale or invalid SePay signature");
		}
		byte[] prefix = (time + ".").getBytes(US_ASCII);
		byte[] signed = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
		System.arraycopy(raw, 0, signed, prefix.length, raw.length);
		verifyHmacSha256(signed, sig.substring(7), webhookSecret, "X-SePay-Signature");

		JsonNode event = readJson(raw, "SEPAY_INVALID_EVENT");
		if (!"in".equals(event.path("transferType").asString("")) || !"VietinBank".equals(event.path("gateway").asString(""))
			|| !event.path("id").isIntegralNumber() || event.path("id").asLong() <= 0
			|| !event.path("transferAmount").isIntegralNumber() || !event.path("transferAmount").canConvertToLong()
			|| event.path("transferAmount").asLong() <= 0) throw invalid();
		String ref = reference(event.path("code").asString(""));
		String eventId = event.path("id").asString();
		long amount = event.path("transferAmount").asLong();
		var attempt = findAttempt.apply(ref).filter(a -> PROVIDER.equals(a.provider()))
			.orElseThrow(() -> new PaymentNotFoundException("Unknown SePay order"));
		if (amount != attempt.amount()) throw invalid();
		// Validate duplicates even after the original payment was refunded, without replaying the transition.
		if (attempt.status() == PaymentStatus.SUCCEEDED) {
			return notification(eventId, ref, attempt.providerReference(), attempt.providerTransactionId(), amount,
				attempt.providerPaidAt() == null ? clock.instant() : attempt.providerPaidAt());
		}
		ProviderPaymentStatus verified = resolve(ref, attempt.providerReference(), event);
		if (verified.normalizedStatus() != PaymentStatus.SUCCEEDED || amount != verified.amount()) {
			throw unavailable("UNCONFIRMED_CREDIT");
		}
		return notification(eventId, ref, verified.providerReference(), verified.providerTransactionId(), amount,
			verified.providerPaidAt());
	}

	private VerifiedPaymentNotification notification(String event, String ref, String order, String tx, long amount, Instant time) {
		return new VerifiedPaymentNotification(PROVIDER, event, ref, order, tx, PaymentStatus.SUCCEEDED, amount, "VND",
			time, sanitizePayload(event, ref, tx, PaymentStatus.SUCCEEDED, amount, "VND", time));
	}

	private static PaymentGatewayException invalid() {
		return new PaymentGatewayException(PaymentGatewayErrorType.INVALID_PAYLOAD, "SEPAY_INVALID_EVENT",
			"Invalid SePay credit notification");
	}

	@Override
	public RefundGatewayResult requestRefund(RefundCommand command) {
		return refundResult(client.refund(command.providerReference(), command.idempotencyKey(), command.amount()),
			command, null);
	}

	@Override
	public RefundGatewayResult queryRefund(RefundCommand command, String knownId) {
		if (knownId != null) return refundResult(client.refund(knownId), command, knownId);
		JsonNode rows = client.refunds(command.providerReference());
		require(rows.isArray());
		if (rows.isEmpty()) {
			// Only the same persisted idempotency key may be used after an ambiguous POST.
			return new RefundGatewayResult(RefundStatus.FAILED, null, true, "NOT_FOUND", "No matching refund");
		}
		require(rows.size() == 1);
		return refundResult(rows.get(0), command, null);
	}

	private static RefundGatewayResult refundResult(JsonNode result, RefundCommand command, String knownId) {
		String id = result.path("refund_id").asString("");
		require(id.matches("[A-Za-z0-9-]{1,128}") && (knownId == null || knownId.equals(id))
			&& command.providerReference().equals(result.path("order_id").asString(""))
			&& code(command.merchantReference()).equals(result.path("order_code").asString(""))
			&& command.amount() == money(result, "amount") && "VND".equals(result.path("currency").asString(""))
			&& "full".equals(result.path("scope").asString(""))
			&& (!result.hasNonNull("transaction_id") || result.path("transaction_id").asString().equals(command.providerTransactionId())));
		String state = result.path("status").asString("");
		RefundStatus status = switch (state) {
			case "succeeded" -> RefundStatus.SUCCEEDED;
			case "pending" -> RefundStatus.PROCESSING;
			case "failed", "rejected" -> RefundStatus.FAILED;
			default -> throw unavailable("UNKNOWN_REFUND");
		};
		return new RefundGatewayResult(status, id, status == RefundStatus.PROCESSING, state, "SePay full refund");
	}
}
