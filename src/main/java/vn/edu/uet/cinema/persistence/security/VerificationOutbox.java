package vn.edu.uet.cinema.persistence.security;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;
import vn.edu.uet.cinema.business.security.VerificationMailSender;

/** Claims a short lease in a transaction; SMTP always runs outside that transaction. */
@Component
public class VerificationOutbox {
    private final JdbcTemplate jdbc;
    private final TransactionOperations tx;
    private final Clock clock;
    private final TokenCipher cipher;
    private final VerificationMailSender sender;
    private final boolean enabled;
    public VerificationOutbox(JdbcTemplate jdbc, TransactionOperations tx, Clock clock, TokenCipher cipher,
        VerificationMailSender sender, @Value("${app.email.worker-enabled:true}") boolean enabled) {
        this.jdbc=jdbc; this.tx=tx; this.clock=clock; this.cipher=cipher; this.sender=sender; this.enabled=enabled;
    }
    @Scheduled(fixedDelayString="${app.email.poll-ms:5000}")
    public void poll() { if(enabled) dispatch(); }

    public void dispatch() {
        for(int i=0;i<50;i++) {
            Message message=tx.execute(status -> {
                var now=clock.instant();
                jdbc.update("delete from verification_outbox where expires_at<=?",Timestamp.from(now));
                var rows=jdbc.query("""
                    select o.id,a.email,o.payload from verification_outbox o join account a on a.id=o.account_id
                    where o.next_attempt_at<=? and (o.lease_until is null or o.lease_until<=?)
                    order by o.next_attempt_at limit 1 for update of o skip locked
                    """,(rs,n)->new Message(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3)),
                    Timestamp.from(now),Timestamp.from(now));
                if(rows.isEmpty()) return null;
                Message m=rows.getFirst();
                jdbc.update("update verification_outbox set lease_until=?,attempts=attempts+1 where id=?",
                    Timestamp.from(now.plusSeconds(120)),m.id());
                return m;
            });
            if(message==null) return;
            try {
                sender.send(message.email(),cipher.decrypt(message.id(),message.payload()));
                jdbc.update("delete from verification_outbox where id=?",message.id());
            } catch(RuntimeException failure) {
                // Never log the exception: SMTP/provider exceptions may include the raw message.
                jdbc.update("update verification_outbox set lease_until=null,next_attempt_at=? where id=?",
                    Timestamp.from(clock.instant().plusSeconds(60)),message.id());
            }
        }
    }
    private record Message(UUID id,String email,String payload) {}
}
