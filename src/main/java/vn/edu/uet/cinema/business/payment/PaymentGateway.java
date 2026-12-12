package vn.edu.uet.cinema.business.payment;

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

	VerifiedPaymentNotification verifyAndParseWebhook(RawWebhookRequest request);

	RefundGatewayResult requestRefund(RefundCommand command);

	RefundGatewayResult queryRefund(String refundIdempotencyKey, String providerRefundId, String providerTransactionId);
}
