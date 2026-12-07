package vn.edu.uet.cinema.api.ratelimit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import vn.edu.uet.cinema.business.RequestLimitExceededException;
import vn.edu.uet.cinema.business.account.AccountService;

public final class ApiRateLimiter {

	private final RateLimitProperties properties;
	private final LongSupplier ticker;
	private final Buckets loginIp;
	private final Buckets loginEmail;
	private final Buckets bookingIp;
	private final Buckets bookingCustomer;
	private final Buckets resendCustomer;

	ApiRateLimiter(RateLimitProperties properties, LongSupplier ticker) {
		this.properties = properties;
		this.ticker = ticker;
		loginIp = new Buckets(properties.loginIp());
		loginEmail = new Buckets(properties.loginEmail());
		bookingIp = new Buckets(properties.bookingIp());
		bookingCustomer = new Buckets(properties.bookingCustomer());
		resendCustomer = new Buckets(properties.resendCustomer());
	}

	public void login(String ip, String email) {
		Key address = new Key(loginIp, ip);
		check(email == null || email.isBlank() ? List.of(address)
			: List.of(address, new Key(loginEmail, emailKey(email))));
	}

	public void booking(String ip, String subject) {
		check(List.of(new Key(bookingIp, ip), new Key(bookingCustomer, subject)));
	}

	public void resend(String subject) {
		check(List.of(new Key(resendCustomer, subject)));
	}

	private static String emailKey(String email) {
		try {
			byte[] address = AccountService.normalizeEmail(email).getBytes(StandardCharsets.UTF_8);
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(address));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is required by the Java runtime", e);
		}
	}

	// Check and charge all dimensions under one lock. A blocked request still uses a turn in an
	// existing bucket, but cannot fill capacity by allocating another key after it is blocked.
	private synchronized void check(List<Key> keys) {
		if (!properties.enabled()) {
			return;
		}
		long now = ticker.getAsLong();
		long retryNanos = 0;
		for (Key key : keys) {
			retryNanos = Math.max(retryNanos, key.buckets().retryNanos(key.value(), now));
		}
		for (Key key : keys) {
			key.buckets().record(key.value(), now, retryNanos == 0);
		}
		if (retryNanos > 0) {
			throw new RequestLimitExceededException("RATE_LIMITED", "Too many requests. Try again later.",
				Duration.ofNanos(retryNanos));
		}
	}

	private record Key(Buckets buckets, String value) {
	}

	private static final class Bucket {
		final long expiresAt;
		int count = 1;

		Bucket(long expiresAt) {
			this.expiresAt = expiresAt;
		}
	}

	private final class Buckets {
		private final Map<String, Bucket> byKey = new LinkedHashMap<>();
		private final int requests;
		private final long windowNanos;

		Buckets(RateLimitProperties.Rule rule) {
			this.requests = rule.requests();
			this.windowNanos = rule.window().toNanos();
		}

		long retryNanos(String key, long now) {
			// Windows have the same duration within each policy, so insertion order is expiry order.
			var entries = byKey.values().iterator();
			while (entries.hasNext() && entries.next().expiresAt - now <= 0) {
				entries.remove();
			}
			Bucket bucket = byKey.get(key);
			if (bucket != null) {
				return bucket.count >= requests ? bucket.expiresAt - now : 0;
			}
			return byKey.size() >= properties.keysPerPolicy()
				? byKey.values().iterator().next().expiresAt - now : 0;
		}

		void record(String key, long now, boolean allowNew) {
			Bucket bucket = byKey.get(key);
			if (bucket != null && bucket.count < requests) {
				bucket.count++;
			} else if (bucket == null && allowNew) {
				byKey.put(key, new Bucket(now + windowNanos));
			}
		}
	}
}
