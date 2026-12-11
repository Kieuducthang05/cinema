package vn.edu.uet.cinema.config;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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
		@Value("${app.payment.sepay.base-url:https://pay-sandbox.sepay.vn}") String sepayBaseUrl,
		@Value("${app.payment.sepay.merchant-id:}") String sepayMerchantId,
		@Value("${app.payment.sepay.secret-key:}") String sepaySecretKey,
        @Value("${app.payment.sepay.api-base-url:https://pgapi-sandbox.sepay.vn}") String sepayApiBaseUrl,
        @Value("${app.payment.sepay.ipn-secret:}") String sepayIpnSecret
	) {
		String normalized = provider == null ? "" : provider.trim().toLowerCase();
		return switch (normalized) {
			case "fake" -> {
				validateFakeSecret(fakeWebhookSecret);
				yield new FakePaymentAdapter(clock, fakeWebhookSecret, fakeCheckoutBaseUrl, objectMapper);
			}
			case "sepay" -> {
				if (sepayMerchantId == null || sepayMerchantId.isBlank()
					|| sepaySecretKey == null || sepaySecretKey.isBlank()
                    || sepayIpnSecret == null || sepayIpnSecret.isBlank()) {
					throw new IllegalStateException(
						"SEPAY_MERCHANT_ID, SEPAY_SECRET_KEY and SEPAY_IPN_SECRET must be set when app.payment.provider=sepay");
				}
				var client = java.net.http.HttpClient.newBuilder().followRedirects(java.net.http.HttpClient.Redirect.NEVER)
                    .connectTimeout(Duration.ofSeconds(5)).build();
                var factory = new org.springframework.http.client.JdkClientHttpRequestFactory(client);
                factory.setReadTimeout(Duration.ofSeconds(10));
                RestClient checkout = RestClient.builder().baseUrl(sepayBaseUrl).requestFactory(factory).build();
                RestClient api = RestClient.builder().baseUrl(sepayApiBaseUrl).requestFactory(factory)
                    .defaultHeaders(headers -> headers.setBasicAuth(sepayMerchantId,sepaySecretKey)).build();
                yield new SePayPaymentAdapter(clock,sepayMerchantId,sepaySecretKey,sepayIpnSecret,checkout,api,objectMapper,sepayBaseUrl);
			}
			default -> throw new IllegalStateException("Unsupported app.payment.provider: " + provider);
		};
	}

	@Bean
	public PaymentService paymentService(
		PaymentTransactionPort transactions,
		PaymentGateway gateway,
		@Value("${app.payment.return-url:http://localhost:8080/payment-result}") String returnUrl,
		@Value("${app.payment.webhook-base-url:http://localhost:8080}") String webhookBaseUrl
	) {
		return new PaymentService(transactions, gateway, returnUrl, webhookBaseUrl);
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
