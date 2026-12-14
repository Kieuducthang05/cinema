package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.Objects;

/** Provider response after creating a hosted checkout session. */
public record CheckoutSession(
	String provider,
	String merchantReference,
	String providerReference,
	String checkoutUrl,
	Instant checkoutExpiresAt,
	String virtualAccount,
	String qrCode
) {
	public CheckoutSession(String provider, String merchantReference, String providerReference,
		String checkoutUrl, Instant checkoutExpiresAt) {
		this(provider, merchantReference, providerReference, checkoutUrl, checkoutExpiresAt, null, null);
	}


	public CheckoutSession {
		if (provider == null || provider.isBlank()) {
			throw new IllegalArgumentException("provider must not be blank");
		}
		if (merchantReference == null || merchantReference.isBlank()) {
			throw new IllegalArgumentException("merchantReference must not be blank");
		}
		if (checkoutUrl == null || checkoutUrl.isBlank()) {
			throw new IllegalArgumentException("checkoutUrl must not be blank");
		}
		Objects.requireNonNull(checkoutExpiresAt, "checkoutExpiresAt is required");
	}
}
