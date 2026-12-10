package vn.edu.uet.cinema.config;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.EnableScheduling;
import vn.edu.uet.cinema.business.security.VerificationMailSender;

@Configuration
@EnableScheduling
public class VerificationMailConfig {
    @Bean
    VerificationMailSender verificationMailSender(@Value("${app.email.delivery:memory}") String mode,
        @Value("${app.email.from:no-reply@cinema.local}") String from, JavaMailSender smtp) {
        if("memory".equals(mode)) return new MemoryMailSender();
        if(!"smtp".equals(mode)) throw new IllegalArgumentException("Email delivery must be memory or smtp");
        return (email,token) -> {
            SimpleMailMessage message=new SimpleMailMessage();
            message.setFrom(from);message.setTo(email);message.setSubject("Verify your Cinema email");
            message.setText("Your verification token (expires shortly): " + token);
            smtp.send(message);
        };
    }
    /** Dev/test mailbox only: bounded, never exposed through an HTTP route or log. */
    public static class MemoryMailSender implements VerificationMailSender {
        private final Map<String,String> messages=new LinkedHashMap<>();
        public synchronized void send(String email,String token) {
            messages.put(email,token);
            if(messages.size()>1000) messages.remove(messages.keySet().iterator().next());
        }
        public synchronized String tokenFor(String email) { return messages.get(email); }
        public synchronized void clear() { messages.clear(); }
    }
}
