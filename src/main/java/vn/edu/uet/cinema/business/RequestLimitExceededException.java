package vn.edu.uet.cinema.business;

import java.time.Duration;

/** The API request limit or a booking-specific quota has been reached. */
public class RequestLimitExceededException extends RuntimeException {
	private final String code;
	private final long retryAfter;

	public RequestLimitExceededException(String code, String message, Duration remaining) {
		super(message);
		this.code = code;
		this.retryAfter = Math.max(1, remaining.toSeconds() + (remaining.getNano() == 0 ? 0 : 1));
	}

	public String code() {
		return code;
	}

	public long retryAfter() {
		return retryAfter;
	}
}
