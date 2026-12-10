package vn.edu.uet.cinema.business.security;
import java.util.UUID;
public interface RequestLimiter {
    void login(String email, String ip);
    void booking(UUID account, String ip);
    void resend(UUID account);
}
