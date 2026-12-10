package vn.edu.uet.cinema.business.security;
import java.time.Instant;
import java.util.UUID;
public interface EmailVerification {
    void issue(UUID account);
    void verify(String token);
    void resend(UUID account);
    Instant verifiedAt(UUID account);
}
