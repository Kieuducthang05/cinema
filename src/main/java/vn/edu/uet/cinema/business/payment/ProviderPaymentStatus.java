package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.Objects;

/** Normalized result of querying a payment's status at the provider. */
public record ProviderPaymentStatus(
	String provider,
	String merchantReference,
	String providerReference,
	String providerTransactionId,
	PaymentStatus normalizedStatus,
	long amount,
	String currency,
	Instant providerPaidAt,
	String rawCode,
	String rawMessage,
	String virtualAccount
) {

	public ProviderPaymentStatus(String provider, String merchantReference, String providerReference,
		String providerTransactionId, PaymentStatus normalizedStatus, long amount, String currency,
		Instant providerPaidAt, String rawCode, String rawMessage) {
		this(provider, merchantReference, providerReference, providerTransactionId, normalizedStatus,
			amount, currency, providerPaidAt, rawCode, rawMessage, null);
	}

	public ProviderPaymentStatus {
		if (provider == null || provider.isBlank()) {
			throw new IllegalArgumentException("provider must not be blank");
		}
		if (merchantReference == null || merchantReference.isBlank()) {
			throw new IllegalArgumentException("merchantReference must not be blank");
		}
		Objects.requireNonNull(normalizedStatus, "normalizedStatus is required");
	}
}
