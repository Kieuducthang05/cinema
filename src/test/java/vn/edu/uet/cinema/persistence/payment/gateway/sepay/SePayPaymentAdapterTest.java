package vn.edu.uet.cinema.persistence.payment.gateway.sepay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.payment.CheckoutSession;
import vn.edu.uet.cinema.business.payment.CreateCheckoutCommand;
import vn.edu.uet.cinema.business.payment.InvalidWebhookSignatureException;
import vn.edu.uet.cinema.business.payment.PaymentGatewayErrorType;
import vn.edu.uet.cinema.business.payment.PaymentGatewayException;
import vn.edu.uet.cinema.business.payment.PaymentStatus;
import vn.edu.uet.cinema.business.payment.ProviderPaymentStatus;
import vn.edu.uet.cinema.business.payment.RawWebhookRequest;
import vn.edu.uet.cinema.business.payment.RefundCommand;
import vn.edu.uet.cinema.business.payment.RefundGatewayResult;
import vn.edu.uet.cinema.business.payment.RefundReason;
import vn.edu.uet.cinema.business.payment.RefundStatus;
import vn.edu.uet.cinema.business.payment.VerifiedPaymentNotification;

class SePayPaymentAdapterTest {

	private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");
	private static final String BASE_URL = "https://pay-sandbox.sepay.vn";
	private static final String MERCHANT_ID = "SP_MERCHANT_01";
	private static final String SECRET = "sepay-sandbox-secret-key-32-bytes";

	private MockRestServiceServer server;
	private SePayPaymentAdapter adapter;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
		server = MockRestServiceServer.bindTo(builder).build();
		adapter = new SePayPaymentAdapter(
			Clock.fixed(NOW, ZoneOffset.UTC),
			MERCHANT_ID,
			SECRET,
			builder.build(),
			new ObjectMapper());
	}

	@Test
	void missingOrderKeepsDeliveryUncertainAndDoesNotAuthorizeResubmission() {
		server.expect(requestTo(BASE_URL + "/v1/orders/CIN-missing"))
			.andExpect(method(HttpMethod.GET))
			.andRespond(withStatus(HttpStatus.NOT_FOUND));

		assertThat(adapter.queryPayment("CIN-missing", null).normalizedStatus()).isEqualTo(PaymentStatus.UNKNOWN);
		assertThat(adapter.supportsCheckoutReplay()).isFalse();
		server.verify();
	}

	@Test
	void createCheckoutAndQueryPaymentMapSePayResponses() {
		server.expect(requestTo(BASE_URL + "/v1/checkout/init"))
			.andExpect(method(HttpMethod.POST))
			.andExpect(header(SePayPaymentAdapter.MERCHANT_HEADER, MERCHANT_ID))
			.andRespond(withSuccess("""
				{
				  "orderId": "sp_ord_123",
				  "checkoutUrl": "https://pay-sandbox.sepay.vn/checkout/sp_ord_123",
				  "expiresAt": "2026-12-08T10:10:00Z"
				}
				""", MediaType.APPLICATION_JSON));

		CheckoutSession session = adapter.createCheckout(new CreateCheckoutCommand(
			UUID.randomUUID(), "CIN-SP-001", 220_000L, "VND", "Booking",
			"http://localhost:8080/return", "http://localhost:8080/api/payments/webhook/sepay",
			NOW.plus(10, ChronoUnit.MINUTES)));

		assertThat(session.provider()).isEqualTo("sepay");
		assertThat(session.providerReference()).isEqualTo("sp_ord_123");
		assertThat(session.checkoutUrl()).isEqualTo("https://pay-sandbox.sepay.vn/checkout/sp_ord_123");
		server.verify();
		server.reset();

		server.expect(requestTo(BASE_URL + "/v1/orders/CIN-SP-001"))
			.andExpect(method(HttpMethod.GET))
			.andRespond(withSuccess("""
				{
				  "orderId": "sp_ord_123",
				  "transactionId": "sp_tx_999",
				  "status": "PAID",
				  "orderAmount": 220000,
				  "currency": "VND",
				  "paidAt": "2026-12-08T10:02:00Z"
				}
				""", MediaType.APPLICATION_JSON));

		ProviderPaymentStatus status = adapter.queryPayment("CIN-SP-001", "sp_ord_123");
		assertThat(status.normalizedStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
		assertThat(status.providerTransactionId()).isEqualTo("sp_tx_999");
		assertThat(status.amount()).isEqualTo(220_000L);
		server.verify();
	}

	@Test
	void verifyAndParseWebhookValidatesSignatureAndRejectsTamperedPayload() throws Exception {
		byte[] body = """
			{
			  "eventId": "sp_evt_1",
			  "orderInvoiceNumber": "CIN-SP-001",
			  "orderId": "sp_ord_123",
			  "transactionId": "sp_tx_999",
			  "status": "COMPLETED",
			  "orderAmount": 220000,
			  "currency": "VND"
			}
			""".getBytes(StandardCharsets.UTF_8);
		String signature = hmacHex(body, SECRET);

		VerifiedPaymentNotification verified = adapter.verifyAndParseWebhook(
			new RawWebhookRequest("sepay", body, Map.of(SePayPaymentAdapter.SIGNATURE_HEADER, signature)));
		assertThat(verified.provider()).isEqualTo("sepay");
		assertThat(verified.merchantReference()).isEqualTo("CIN-SP-001");
		assertThat(verified.normalizedStatus()).isEqualTo(PaymentStatus.SUCCEEDED);

		assertThatThrownBy(() -> adapter.verifyAndParseWebhook(
			new RawWebhookRequest("sepay", body, Map.of(SePayPaymentAdapter.SIGNATURE_HEADER, "bad-sig"))))
			.isInstanceOf(InvalidWebhookSignatureException.class);
	}

	@Test
	void requestRefundHandlesSuccessUnsupportedSandboxAnd5xxRetryable() {
		RefundCommand cmd = new RefundCommand(
			UUID.randomUUID(), "refund-sp-1", "CIN-SP-001", "sp_tx_999",
			220_000L, "VND", RefundReason.SHOWTIME_CANCELLED);

		server.expect(requestTo(BASE_URL + "/v1/refunds"))
			.andExpect(method(HttpMethod.POST))
			.andExpect(header("Idempotency-Key", "refund-sp-1"))
			.andRespond(withSuccess("{\"refundId\":\"sp_ref_1\",\"status\":\"SUCCEEDED\"}", MediaType.APPLICATION_JSON));

		RefundGatewayResult ok = adapter.requestRefund(cmd);
		assertThat(ok.normalizedStatus()).isEqualTo(RefundStatus.SUCCEEDED);
		assertThat(ok.providerRefundId()).isEqualTo("sp_ref_1");
		server.verify();
		server.reset();

		server.expect(requestTo(BASE_URL + "/v1/refunds"))
			.andRespond(withStatus(HttpStatus.NOT_IMPLEMENTED));
		RefundGatewayResult unsupported = adapter.requestRefund(cmd);
		assertThat(unsupported.normalizedStatus()).isEqualTo(RefundStatus.FAILED);
		assertThat(unsupported.retryable()).isFalse();
		assertThat(unsupported.rawCode()).isEqualTo("SEPAY_REFUND_UNSUPPORTED");
		server.verify();
		server.reset();

		server.expect(requestTo(BASE_URL + "/v1/refunds"))
			.andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
		assertThatThrownBy(() -> adapter.requestRefund(cmd))
			.isInstanceOf(PaymentGatewayException.class)
			.satisfies(ex -> assertThat(((PaymentGatewayException) ex).errorType())
				.isEqualTo(PaymentGatewayErrorType.RETRYABLE_FAILURE));

		server.verify();
	}

	private static String hmacHex(byte[] body, String secret) throws GeneralSecurityException {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		return HexFormat.of().formatHex(mac.doFinal(body));
	}
}
