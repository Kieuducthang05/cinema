package vn.edu.uet.cinema.persistence.payment.gateway.sepay;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.payment.*;

class SePayPaymentAdapterTest {
	private static final String BANK = UUID.randomUUID().toString();
	private static final String ORDER = UUID.randomUUID().toString();
	private static final String BASE = "https://sandbox.invalid/v2/bank-accounts/" + BANK;
	private static final UUID ID = UUID.fromString("552a86d4-6571-44d8-8e40-08dcc8ca3cd3");
	private static final String CODE = "CIN552A86D4657144D88E4008DCC8CA3CD3";
	private static final Instant NOW = Instant.parse("2026-12-14T10:30:00Z");
	private final RestClient.Builder http = RestClient.builder().baseUrl("https://sandbox.invalid/v2");
	private final MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
	private final SePayPaymentAdapter adapter = new SePayPaymentAdapter(Clock.fixed(NOW, ZoneOffset.UTC),
		BANK, "sandbox-webhook-test-secret", http.build(), new ObjectMapper());
	private final RefundCommand refund = new RefundCommand(UUID.randomUUID(), "refund-" + ID,
		"CIN-" + ID, "credit", 100000, "VND", RefundReason.SHOWTIME_CANCELLED, ORDER);

	@AfterEach
	void verifyRequests() {
		server.verify();
	}

	@Test
	void unknownCheckoutCanRecoverOrderAndVaWithoutSendingAnotherCreate() {
		server.expect(requestTo(BASE + "/orders?per_page=100&page=1")).andRespond(withSuccess("""
			{"status":"success","data":[{"order_code":"OTHER"}],"meta":{"pagination":{"has_more":true}}}
			""", MediaType.APPLICATION_JSON));
		server.expect(requestTo(BASE + "/orders?per_page=100&page=2")).andRespond(withSuccess("""
			{"status":"success","data":[{"id":"%s","order_code":"%s","amount":100000,"paid_amount":0,
			"status":"Pending","bank_name":"VietinBank","va":[{"va_number":"SBSEPAYORDTEST","amount":100000}]}]}
			""".formatted(ORDER, CODE), MediaType.APPLICATION_JSON));
		var status = adapter.queryPayment("CIN-" + ID, null);
		assertThat(status.providerReference()).isEqualTo(ORDER);
		assertThat(status.normalizedStatus()).isEqualTo(PaymentStatus.PENDING);
		assertThat(status.virtualAccount()).isEqualTo("SBSEPAYORDTEST");
		assertThat(adapter.supportsCheckoutReplay()).isFalse();
	}

	@Test
	void untrustedCreateResponseCannotRedirectToArbitraryHostOrChangeAmount() {
		server.expect(requestTo(BASE + "/orders")).andRespond(withSuccess("""
			{"status":"success","data":{"id":"%s","order_code":"%s","amount":1,"status":"Pending",
			"va_number":"SBSEPAYORDTEST","qr_code_url":"https://other.invalid"}}
			""".formatted(ORDER, CODE), MediaType.APPLICATION_JSON));
		assertThatThrownBy(() -> adapter.createCheckout(new CreateCheckoutCommand(ID, "CIN-" + ID, 100000,
			"VND", UUID.randomUUID(), NOW.plusSeconds(300)))).isInstanceOf(PaymentGatewayException.class);
	}

	@Test
	void missingOrStaleSignatureCannotReadTheBooking() {
		for (var headers : java.util.List.of(Map.<String, String>of(), Map.of("X-SePay-Timestamp",
			Long.toString(NOW.getEpochSecond() - 301), "X-SePay-Signature", "sha256=" + "0".repeat(64)))) {
			var request = new RawWebhookRequest("sepay", "{}".getBytes(UTF_8), headers);
			assertThatThrownBy(() -> adapter.verifyAndParseWebhook(request, ignored -> Optional.empty()))
				.isInstanceOf(InvalidWebhookSignatureException.class);
		}
	}

	@Test
	void lostRefundCanOnlyRetryWithPersistedKeyAfterEmptyQuery() {
		server.expect(requestTo(BASE + "/refunds?order=" + ORDER)).andRespond(withSuccess(
			"{\"status\":\"success\",\"data\":[]}", MediaType.APPLICATION_JSON));
		server.expect(requestTo(BASE + "/orders/" + ORDER + "/refund"))
			.andExpect(header("X-Idempotency-Key", "refund-" + ID))
			.andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY).body("private response"));
		var status = adapter.queryRefund(refund, null);
		assertThat(status.normalizedStatus()).isEqualTo(RefundStatus.FAILED);
		assertThat(status.retryable()).isTrue();
		assertThatThrownBy(() -> adapter.requestRefund(refund)).isInstanceOf(PaymentGatewayException.class)
			.hasMessageNotContaining("private response");
	}

	@Test
	void neverAcceptOtherRefundIdOrderOrAmount() {
		for (String data : java.util.List.of(result("RF-2", ORDER, 100000), result("RF-1", BANK, 100000),
			result("RF-1", ORDER, 99000))) {
			server.expect(requestTo(BASE + "/refunds/RF-1")).andRespond(withSuccess(data, MediaType.APPLICATION_JSON));
		}
		for (int i = 0; i < 3; i++) {
			assertThatThrownBy(() -> adapter.queryRefund(refund, "RF-1")).isInstanceOf(PaymentGatewayException.class);
		}
	}

	@Test
	void unknownRefundOrTransportFailureCannotAuthorizeANewPayment() {
		server.expect(requestTo(BASE + "/refunds/RF-1")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
		server.expect(requestTo(BASE + "/refunds/RF-1")).andRespond(withSuccess(
			result("RF-1", ORDER, 100000).replace("succeeded", "unknown"), MediaType.APPLICATION_JSON));
		for (int i = 0; i < 2; i++) {
			assertThatThrownBy(() -> adapter.queryRefund(refund, "RF-1")).isInstanceOf(PaymentGatewayException.class);
		}
	}

	@Test
	void refusedRefundIsTerminal() {
		server.expect(requestTo(BASE + "/refunds/RF-1")).andRespond(withSuccess(
			result("RF-1", ORDER, 100000).replace("succeeded", "rejected"), MediaType.APPLICATION_JSON));
		var result = adapter.queryRefund(refund, "RF-1");
		assertThat(result.normalizedStatus()).isEqualTo(RefundStatus.FAILED);
		assertThat(result.retryable()).isFalse();
	}

	private static String result(String id, String order, long amount) {
		return """
			{"status":"success","data":{"refund_id":"%s","order_id":"%s","order_code":"%s",
			"scope":"full","currency":"VND","amount":%d,"status":"succeeded"}}
			""".formatted(id, order, CODE, amount);
	}
}
