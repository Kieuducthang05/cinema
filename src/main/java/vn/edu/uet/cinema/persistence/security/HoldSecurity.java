package vn.edu.uet.cinema.persistence.security;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.booking.Booking;
import vn.edu.uet.cinema.business.security.*;

/** Must run inside the booking transaction, AFTER locking the showtime. */
@Component
public class HoldSecurity {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final boolean quotaEnabled, verificationRequired;
    private final int limit;
    private final Duration window;
    public HoldSecurity(JdbcTemplate jdbc, Clock clock,
        @Value("${app.security.hold.quota-enabled:true}") boolean quotaEnabled,
        @Value("${app.security.hold.verification-required:true}") boolean verificationRequired,
        @Value("${app.security.hold.limit:3}") int limit,
        @Value("${app.security.hold.window:PT30M}") Duration window) {
        this.jdbc=jdbc; this.clock=clock; this.quotaEnabled=quotaEnabled; this.verificationRequired=verificationRequired;
        this.limit=limit; this.window=window;
        if (limit<1 || window.toMillis()<1) throw new IllegalArgumentException("Hold quota must be positive");
    }
    public void check(Booking booking, Instant now) {
        List<Boolean> rows=jdbc.query("select email_verified_at is not null from account where id=? for update",
            (rs,n)->rs.getBoolean(1),booking.customerId());
        if(rows.isEmpty()) throw new NotFoundException("Account not found");
        if(verificationRequired && !rows.getFirst()) throw new EmailNotVerifiedException();
        if(!quotaEnabled) return;
        // Use a new statement after the account lock so a concurrent commit is visible.
        // Keep the exact expiry boundary even between periodic cleanup runs.
        List<Instant> history = jdbc.query("""
            with expired as (
                delete from hold_created where account_id=? and created_at<=?
            )
            select created_at from hold_created where account_id=? and created_at>?
            order by created_at desc offset ? limit 1
            """, (rs,n) -> rs.getTimestamp(1).toInstant(),
            booking.customerId(), Timestamp.from(now.minus(window)),
            booking.customerId(), Timestamp.from(now.minus(window)), limit - 1);
        if (!history.isEmpty()) {
            Instant release=history.getFirst().plus(window);
            throw new RateLimitException("HOLD_QUOTA_EXCEEDED",Math.max(1,(Duration.between(now,release).toMillis()+999)/1000));
        }
    }
    public void record(Booking booking, Instant now) {
        if(quotaEnabled) jdbc.update("insert into hold_created(account_id,booking_id,created_at) values(?,?,?)",
            booking.customerId(),booking.id(),Timestamp.from(now));
    }
    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString="${app.security.hold.cleanup-ms:60000}")
    public void cleanup() {
        jdbc.update("delete from hold_created where created_at<=?",Timestamp.from(clock.instant().minus(window)));
    }
}
