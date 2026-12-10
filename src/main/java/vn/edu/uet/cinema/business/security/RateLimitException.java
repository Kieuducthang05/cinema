package vn.edu.uet.cinema.business.security;
public class RateLimitException extends RuntimeException {
    private final String code;
    private final long retryAfter;
    public RateLimitException(String code, long retryAfter) {
        super("Request limit exceeded; try again later");
        this.code = code;
        this.retryAfter = Math.max(1, retryAfter);
    }
    public String code() { return code; }
    public long retryAfter() { return retryAfter; }
}
