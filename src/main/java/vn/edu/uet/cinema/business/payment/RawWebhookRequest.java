package vn.edu.uet.cinema.business.payment;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

/** Raw HTTP webhook payload and headers preserved for signature verification. */
public record RawWebhookRequest(
	String provider,
	byte[] rawBody,
	Map<String, String> headers
) {

	public RawWebhookRequest {
		if (provider == null || provider.isBlank()) {
			throw new IllegalArgumentException("provider must not be blank");
		}
		Objects.requireNonNull(rawBody, "rawBody is required");
		rawBody = rawBody.clone();
		headers = headers == null ? Map.of() : Map.copyOf(headers);
	}

	@Override
	public byte[] rawBody() {
		return rawBody.clone();
	}

	/** Case-insensitive header lookup. */
	public String header(String name) {
		if (name == null) {
			return null;
		}
		String exact = headers.get(name);
		if (exact != null) {
			return exact;
		}
		for (Map.Entry<String, String> entry : headers.entrySet()) {
			if (entry.getKey().equalsIgnoreCase(name)) {
				return entry.getValue();
			}
		}
		return null;
	}

	@Override
	public boolean equals(Object o) {
		return this == o || (o instanceof RawWebhookRequest other
			&& provider.equals(other.provider)
			&& Arrays.equals(rawBody, other.rawBody)
			&& headers.equals(other.headers));
	}

	@Override
	public int hashCode() {
		int result = Objects.hash(provider, headers);
		result = 31 * result + Arrays.hashCode(rawBody);
		return result;
	}
}
