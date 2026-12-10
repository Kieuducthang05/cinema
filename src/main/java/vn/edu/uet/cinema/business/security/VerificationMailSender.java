package vn.edu.uet.cinema.business.security;
public interface VerificationMailSender {
    void send(String email, String token);
}
