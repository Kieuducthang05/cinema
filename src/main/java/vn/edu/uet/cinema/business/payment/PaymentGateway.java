package vn.edu.uet.cinema.business.payment;

import java.util.Optional;
import java.util.function.Function;

/**
 * Provider-agnostic outbound port for hosted checkout, payment query, webhook verification, and full refunds.
 */
public interface PaymentGateway {

	String providerCode();

	CheckoutSession createCheckout(CreateCheckoutCommand command);

	/** True only if concurrent creates with one merchant reference resolve to the same checkout. */
	default boolean supportsCheckoutReplay() {
		return false;
	}

	ProviderPaymentStatus queryPayment(String merchantReference, String providerReference);

	VerifiedPaymentNotification verifyAndParseWebhook(RawWebhookRequest request,
		Function<String, Optional<PaymentAttempt>> findAttempt);

	RefundGatewayResult requestRefund(RefundCommand command);

	RefundGatewayResult queryRefund(RefundCommand command, String providerRefundId);
}
