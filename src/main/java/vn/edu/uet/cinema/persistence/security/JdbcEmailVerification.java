package vn.edu.uet.cinema.persistence.security;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.security.*;

@Component
public class JdbcEmailVerification implements EmailVerification {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final TokenCipher cipher;
    private final Duration ttl;
    private final SecureRandom random=new SecureRandom();
    public JdbcEmailVerification(JdbcTemplate jdbc,Clock clock,TokenCipher cipher,
        @Value("${app.email.token-ttl:PT30M}") Duration ttl) {
        this.jdbc=jdbc;this.clock=clock;this.cipher=cipher;this.ttl=ttl;
        if(ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("Token TTL must be positive");
    }
    @Transactional
    public void issue(UUID account) { lockAccount(account); rotate(account); }
    @Transactional
    public void resend(UUID account) {
        if(lockAccount(account)==null) rotate(account); // Already verified: same 202, no new email.
    }
    private Instant lockAccount(UUID account) {
        var rows=jdbc.query("select email_verified_at from account where id=? for update",(rs,n)-> {
            Timestamp t=rs.getTimestamp(1); return Optional.ofNullable(t).map(Timestamp::toInstant);
        },account);
        if(rows.isEmpty()) throw new NotFoundException("Account not found");
        return rows.getFirst().orElse(null);
    }
    private void rotate(UUID account) {
        Instant now=clock.instant();
        byte[] bytes=new byte[32];random.nextBytes(bytes);
        String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("insert into email_verification_token(account_id,token_hash,expires_at,used_at) values(?,?,?,null) on conflict(account_id) do update set token_hash=excluded.token_hash,expires_at=excluded.expires_at,used_at=null",
            account,JdbcRequestLimiter.hash(token),Timestamp.from(now.plus(ttl)));
        jdbc.update("delete from verification_outbox where account_id=?",account);
        jdbc.update("insert into verification_outbox(id,account_id,payload,expires_at,next_attempt_at) values(?,?,?,?,?)",
            UUID.randomUUID(),account,cipher.encrypt(token),Timestamp.from(now.plus(ttl)),Timestamp.from(now));
    }
    @Transactional
    public void verify(String token) {
        if(token==null || token.length()>256) throw new InvalidVerificationException();
        String hash=JdbcRequestLimiter.hash(token);
        List<UUID> accounts=jdbc.query("select account_id from email_verification_token where token_hash=?",(rs,n)->rs.getObject(1,UUID.class),hash);
        if(accounts.isEmpty()) throw new InvalidVerificationException();
        UUID account=accounts.getFirst();lockAccount(account); // All verification/resend operations lock account first.
        Instant now=clock.instant();
        int consumed=jdbc.update("update email_verification_token set used_at=? where account_id=? and token_hash=? and used_at is null and expires_at>?",
            Timestamp.from(now),account,hash,Timestamp.from(now));
        if(consumed!=1) throw new InvalidVerificationException();
        jdbc.update("update account set email_verified_at=coalesce(email_verified_at,?) where id=?",Timestamp.from(now),account);
        jdbc.update("delete from verification_outbox where account_id=?",account);
    }
    public Instant verifiedAt(UUID account) {
        var rows=jdbc.query("select email_verified_at from account where id=?",(rs,n)->Optional.ofNullable(rs.getTimestamp(1)).map(Timestamp::toInstant),account);
        if(rows.isEmpty()) throw new NotFoundException("Account not found");
        return rows.getFirst().orElse(null);
    }
}
