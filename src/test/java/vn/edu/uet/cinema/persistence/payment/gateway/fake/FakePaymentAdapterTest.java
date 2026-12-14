package vn.edu.uet.cinema.persistence.payment.gateway.fake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter.CheckoutBehavior;
import vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter.RefundBehavior;

class FakePaymentAdapterTest {

	private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");
	private static final String SECRET = "test-fake-webhook-secret-32-bytes";

	private FakePaymentAdapter adapter;

	@BeforeEach
	void setUp() {
		adapter = new FakePaymentAdapter(
			Clock.fixed(NOW, ZoneOffset.UTC),
			SECRET,
			"http://localhost:8080/fake-checkout",
			new ObjectMapper());
	}

	@Test
	void createCheckoutAndQueryPaymentAreDeterministic() {
		CreateCheckoutCommand command = checkoutCommand("CIN-001", 220_000L);

		CheckoutSession first = adapter.createCheckout(command);
		CheckoutSession second = adapter.createCheckout(command);

		assertThat(first.provider()).isEqualTo("fake");
		assertThat(first.merchantReference()).isEqualTo("CIN-001");
		assertThat(first.checkoutUrl()).isEqualTo("http://localhost:8080/fake-checkout/CIN-001");
		assertThat(second.providerReference()).isEqualTo(first.providerReference());

		ProviderPaymentStatus initialStatus = adapter.queryPayment("CIN-001", first.providerReference());
		assertThat(initialStatus.normalizedStatus()).isEqualTo(PaymentStatus.PENDING);
		assertThat(initialStatus.amount()).isEqualTo(220_000L);
		assertThat(initialStatus.currency()).isEqualTo("VND");

		adapter.simulateProviderPaymentStatus("CIN-001", PaymentStatus.SUCCEEDED, "fake_tx_123");
		ProviderPaymentStatus paidStatus = adapter.queryPayment("CIN-001", first.providerReference());
		assertThat(paidStatus.normalizedStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
		assertThat(paidStatus.providerTransactionId()).isEqualTo("fake_tx_123");
		assertThat(paidStatus.providerPaidAt()).isEqualTo(NOW);
	}

	@Test
	void checkoutTimeoutAfterAcceptedCanBeRecoveredByQueryPayment() {
		adapter.setCheckoutBehavior("CIN-TIMEOUT", CheckoutBehavior.TIMEOUT_AFTER_PROVIDER_ACCEPTED);
		CreateCheckoutCommand command = checkoutCommand("CIN-TIMEOUT", 150_000L);

		assertThatThrownBy(() -> adapter.createCheckout(command))
			.isInstanceOf(PaymentGatewayException.class)
			.satisfies(ex -> {
				PaymentGatewayException pge = (PaymentGatewayException) ex;
				assertThat(pge.errorType()).isEqualTo(PaymentGatewayErrorType.TIMEOUT_UNKNOWN);
				assertThat(pge.errorCode()).isEqualTo("FAKE_TIMEOUT");
			});

		ProviderPaymentStatus status = adapter.queryPayment("CIN-TIMEOUT", null);
		assertThat(status.normalizedStatus()).isEqualTo(PaymentStatus.PENDING);
		assertThat(status.providerReference()).startsWith("fake_ref_");
	}

	@Test
	void terminalCheckoutRejectionThrowsTerminalFailure() {
		adapter.setCheckoutBehavior("CIN-REJECT", CheckoutBehavior.TERMINAL_REJECT);

		assertThatThrownBy(() -> adapter.createCheckout(checkoutCommand("CIN-REJECT", 100_000L)))
			.isInstanceOf(PaymentGatewayException.class)
			.satisfies(ex -> assertThat(((PaymentGatewayException) ex).errorType())
				.isEqualTo(PaymentGatewayErrorType.TERMINAL_FAILURE));
	}

	@Test
	void verifyWebhookValidatesHmacSignatureAndSanitizesPayload() {
		byte[] body = """
			{
			  "eventId": "evt_001",
			  "merchantReference": "CIN-001",
			  "providerReference": "fake_ref_1",
			  "providerTransactionId": "fake_tx_1",
			  "status": "SUCCEEDED",
			  "amount": 220000,
			  "currency": "VND",
			  "occurredAt": "2026-12-08T10:02:00Z",
			  "secretLeak": "should_not_appear"
			}
			""".getBytes(StandardCharsets.UTF_8);
		String signature = adapter.signWebhookPayload(body);

		VerifiedPaymentNotification notification = adapter.verifyAndParseWebhook(
			new RawWebhookRequest("fake", body, Map.of("x-fake-signature", signature)), ignored -> Optional.empty());

		assertThat(notification.provider()).isEqualTo("fake");
		assertThat(notification.eventId()).isEqualTo("evt_001");
		assertThat(notification.merchantReference()).isEqualTo("CIN-001");
		assertThat(notification.providerTransactionId()).isEqualTo("fake_tx_1");
		assertThat(notification.normalizedStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
		assertThat(notification.amount()).isEqualTo(220_000L);
		assertThat(notification.currency()).isEqualTo("VND");
		assertThat(notification.sanitizedPayload()).doesNotContain("should_not_appear").doesNotContain(SECRET);
	}

	@Test
	void verifyWebhookRejectsMissingOrInvalidSignature() {
		byte[] body = "{\"eventId\":\"evt_002\"}".getBytes(StandardCharsets.UTF_8);

		assertThatThrownBy(() -> adapter.verifyAndParseWebhook(new RawWebhookRequest("fake", body, Map.of()), ignored -> Optional.empty()))
			.isInstanceOf(InvalidWebhookSignatureException.class);

		assertThatThrownBy(() -> adapter.verifyAndParseWebhook(
			new RawWebhookRequest("fake", body, Map.of(FakePaymentAdapter.SIGNATURE_HEADER, "deadbeef")), ignored -> Optional.empty()))
			.isInstanceOf(InvalidWebhookSignatureException.class);
	}

	@Test
	void refundIsIdempotentAndSupportsTimeoutRecoveryAndRetryClassification() {
		RefundCommand cmd = new RefundCommand(
			UUID.randomUUID(),
			"refund-key-001",
			"CIN-001",
			"fake_tx_1",
			220_000L,
			"VND",
			RefundReason.SHOWTIME_CANCELLED, null);

		RefundGatewayResult first = adapter.requestRefund(cmd);
		RefundGatewayResult replay = adapter.requestRefund(cmd);

		assertThat(first.normalizedStatus()).isEqualTo(RefundStatus.SUCCEEDED);
		assertThat(replay.providerRefundId()).isEqualTo(first.providerRefundId());
		assertThat(adapter.createdRefundCount()).isEqualTo(1);

		// Timeout after provider accepted refund -> queryRefund recovers the same providerRefundId
		adapter.setRefundBehavior("refund-key-timeout", RefundBehavior.TIMEOUT_AFTER_PROVIDER_REFUNDED);
		RefundCommand timeoutCmd = new RefundCommand(
			UUID.randomUUID(), "refund-key-timeout", "CIN-002", "fake_tx_2",
			100_000L, "VND", RefundReason.LATE_PAYMENT, null);

		assertThatThrownBy(() -> adapter.requestRefund(timeoutCmd))
			.isInstanceOf(PaymentGatewayException.class)
			.satisfies(ex -> assertThat(((PaymentGatewayException) ex).errorType())
				.isEqualTo(PaymentGatewayErrorType.TIMEOUT_UNKNOWN));

		RefundGatewayResult recovered = adapter.queryRefund(timeoutCmd, null);
		assertThat(recovered.normalizedStatus()).isEqualTo(RefundStatus.SUCCEEDED);
		assertThat(recovered.providerRefundId()).startsWith("fake_refund_");

		// Retryable vs terminal error
		adapter.setRefundBehavior("refund-key-retry", RefundBehavior.RETRYABLE_ERROR);
		assertThatThrownBy(() -> adapter.requestRefund(new RefundCommand(
			UUID.randomUUID(), "refund-key-retry", "CIN-003", "fake_tx_3",
			100_000L, "VND", RefundReason.LATE_PAYMENT, null)))
			.isInstanceOf(PaymentGatewayException.class)
			.satisfies(ex -> assertThat(((PaymentGatewayException) ex).errorType())
				.isEqualTo(PaymentGatewayErrorType.RETRYABLE_FAILURE));

		adapter.setRefundBehavior("refund-key-terminal", RefundBehavior.TERMINAL_ERROR);
		RefundGatewayResult terminal = adapter.requestRefund(new RefundCommand(
			UUID.randomUUID(), "refund-key-terminal", "CIN-004", "fake_tx_4",
			100_000L, "VND", RefundReason.LATE_PAYMENT, null));
		assertThat(terminal.normalizedStatus()).isEqualTo(RefundStatus.FAILED);
		assertThat(terminal.retryable()).isFalse();
	}

	private static CreateCheckoutCommand checkoutCommand(String merchantReference, long amount) {
		return new CreateCheckoutCommand(
			UUID.randomUUID(),
			merchantReference,
			amount,
			"VND",
			UUID.randomUUID(),
			NOW.plus(10, ChronoUnit.MINUTES));
	}
}
