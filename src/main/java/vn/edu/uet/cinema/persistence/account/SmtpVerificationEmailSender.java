package vn.edu.uet.cinema.persistence.account;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "spring.mail.host")
class SmtpVerificationEmailSender implements VerificationEmailSender {

	private final JavaMailSender mail;
	private final EmailVerificationProperties properties;

	SmtpVerificationEmailSender(JavaMailSender mail, EmailVerificationProperties properties) {
		this.mail = mail;
		this.properties = properties;
	}

	@Override
	public void send(String recipient, String token) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(properties.from());
		message.setTo(recipient);
		message.setSubject("Verify your Cinema account");
		message.setText("Enter this code in Cinema to verify your email address:\n\n" + token
			+ "\n\nIf you did not register, you can ignore this message.");
		mail.send(message);
	}
}
