package vn.edu.uet.cinema.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.payment.PaymentGateway;
import vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter;
import vn.edu.uet.cinema.persistence.payment.gateway.sepay.SePayPaymentAdapter;

class PaymentConfigTest {

	private final PaymentConfig config = new PaymentConfig();
	private final Clock clock = Clock.systemUTC();
	private final ObjectMapper objectMapper = new ObjectMapper();

	@Test
	void createsFakePaymentAdapterWhenConfiguredWithValidSecret() {
		PaymentGateway gateway = config.paymentGateway(
			clock, objectMapper, "fake",
			"test-fake-webhook-secret-32-bytes",
			"http://localhost:8080/fake-checkout",
			"https://pay-sandbox.sepay.vn",
			"", "", "https://pgapi-sandbox.sepay.vn", "");

		assertThat(gateway).isInstanceOf(FakePaymentAdapter.class);
		assertThat(gateway.providerCode()).isEqualTo("fake");
	}

	@Test
	void failsFastWhenFakeSecretIsTooShortOrMissing() {
		assertThatThrownBy(() -> config.paymentGateway(
			clock, objectMapper, "fake", "short",
			"http://localhost:8080/fake-checkout", "https://pay-sandbox.sepay.vn", "", "", "https://pgapi-sandbox.sepay.vn", ""))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("FAKE_PAYMENT_WEBHOOK_SECRET");
	}

	@Test
	void createsSepayAdapterWhenCredentialsProvidedAndFailsFastWhenMissing() {
		PaymentGateway sepay = config.paymentGateway(
			clock, objectMapper, "sepay", "test-fake-webhook-secret-32-bytes",
			"http://localhost:8080/fake-checkout", "https://pay-sandbox.sepay.vn",
			"SP_MERCHANT_01", "sepay-secret-32-bytes", "https://pgapi-sandbox.sepay.vn", "separate-ipn-secret");
		assertThat(sepay).isInstanceOf(SePayPaymentAdapter.class);
		assertThat(sepay.providerCode()).isEqualTo("sepay");

		assertThatThrownBy(() -> config.paymentGateway(
			clock, objectMapper, "sepay", "test-fake-webhook-secret-32-bytes",
			"http://localhost:8080/fake-checkout", "https://pay-sandbox.sepay.vn", "", "", "https://pgapi-sandbox.sepay.vn", ""))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("SEPAY_MERCHANT_ID");

		assertThatThrownBy(() -> config.paymentGateway(
			clock, objectMapper, "unknown-psp", "test-fake-webhook-secret-32-bytes",
			"http://localhost:8080/fake-checkout", "https://pay-sandbox.sepay.vn", "", "", "https://pgapi-sandbox.sepay.vn", ""))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("Unsupported app.payment.provider");
	}
}
