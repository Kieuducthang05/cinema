package vn.edu.uet.cinema.config;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.payment.PaymentGateway;
import vn.edu.uet.cinema.business.payment.PaymentService;
import vn.edu.uet.cinema.business.payment.PaymentTransactionPort;
import vn.edu.uet.cinema.business.payment.RefundService;
import vn.edu.uet.cinema.business.payment.RefundTransactionPort;
import vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter;
import vn.edu.uet.cinema.persistence.payment.gateway.sepay.SePayPaymentAdapter;

/**
 * Wires the active {@link PaymentGateway} adapter (B1) and fails fast on missing provider credentials.
 */
@Configuration
public class PaymentConfig {

	@Bean
	public PaymentGateway paymentGateway(
		Clock clock,
		ObjectMapper objectMapper,
		@Value("${app.payment.provider:fake}") String provider,
		@Value("${app.payment.fake.webhook-secret:}") String fakeWebhookSecret,
		@Value("${app.payment.fake.checkout-base-url:http://localhost:8080/fake-checkout}") String fakeCheckoutBaseUrl,
		@Value("${app.payment.sepay.bank-account-id:}") String accountId,
		@Value("${app.payment.sepay.token:}") String token,
		@Value("${app.payment.sepay.webhook-secret:}") String secret
	) {
		String normalized = provider == null ? "" : provider.trim().toLowerCase();
		return switch (normalized) {
			case "fake" -> {
				validateFakeSecret(fakeWebhookSecret);
				yield new FakePaymentAdapter(clock, fakeWebhookSecret, fakeCheckoutBaseUrl, objectMapper);
			}
			case "sepay" -> {
				if (accountId == null || !accountId.matches("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}")
					|| token == null || token.isBlank() || secret == null || secret.isBlank() || secret.length() < 16) {
					throw new IllegalStateException("Set SEPAY_SANDBOX_BANK_ACCOUNT_ID, SEPAY_SANDBOX_API_TOKEN and "
						+ "SEPAY_SANDBOX_WEBHOOK_SECRET for SePay API v2");
				}
				var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
					.connectTimeout(Duration.ofSeconds(4)).followRedirects(HttpClient.Redirect.NEVER).build());
				factory.setReadTimeout(Duration.ofSeconds(10));
				var client = RestClient.builder().requestFactory(factory)
					.baseUrl("https://userapi-sandbox.sepay.vn/v2")
					.defaultHeaders(headers -> headers.setBearerAuth(token)).build();
				yield new SePayPaymentAdapter(clock, accountId, secret, client, objectMapper);
			}
			default -> throw new IllegalStateException("Unsupported app.payment.provider: " + provider);
		};
	}

	@Bean
	public PaymentService paymentService(PaymentTransactionPort transactions, PaymentGateway gateway) {
		return new PaymentService(transactions, gateway);
	}

	@Bean
	public RefundService refundService(
		RefundTransactionPort transactions,
		PaymentGateway gateway,
		@Value("${app.payment.refund.lease-duration:PT2M}") Duration leaseDuration,
		@Value("${app.payment.refund.max-attempts:5}") int maxAttempts,
		@Value("${app.payment.refund.base-backoff:PT10S}") Duration baseBackoff
	) {
		return new RefundService(transactions, gateway, leaseDuration, maxAttempts, baseBackoff);
	}

	private static void validateFakeSecret(String secret) {
		if (secret == null || secret.isBlank() || secret.getBytes(StandardCharsets.UTF_8).length < 16) {
			throw new IllegalStateException("FAKE_PAYMENT_WEBHOOK_SECRET must be at least 16 bytes");
		}
	}
}
