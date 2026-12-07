package vn.edu.uet.cinema.persistence.account;

public interface VerificationEmailSender {
	void send(String recipient, String token);
}
