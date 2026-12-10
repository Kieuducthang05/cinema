package vn.edu.uet.cinema.persistence.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;
import vn.edu.uet.cinema.business.account.AccountService;
import vn.edu.uet.cinema.business.security.*;

/** Shared, bounded sliding windows. One short advisory lock makes multi-bucket checks atomic. */
@Component
public class JdbcRequestLimiter implements RequestLimiter {
    private final JdbcTemplate jdbc;
    private final TransactionOperations tx;
    private final Clock clock;
    private final boolean enabled;
    private final int emailLimit, ipLimit, bookingLimit, bookingIpLimit, resendLimit, maximumKeys;
    private final Duration loginWindow, bookingWindow, resendWindow;
    public JdbcRequestLimiter(JdbcTemplate jdbc, TransactionOperations tx, Clock clock,
        @Value("${app.security.rate.enabled:true}") boolean enabled,
        @Value("${app.security.rate.login-email:5}") int emailLimit,
        @Value("${app.security.rate.login-ip:20}") int ipLimit,
        @Value("${app.security.rate.booking-account:10}") int bookingLimit,
        @Value("${app.security.rate.booking-ip:60}") int bookingIpLimit,
        @Value("${app.security.rate.resend-account:3}") int resendLimit,
        @Value("${app.security.rate.maximum-keys:100000}") int maximumKeys,
        @Value("${app.security.rate.login-window:PT5M}") Duration loginWindow,
        @Value("${app.security.rate.booking-window:PT1M}") Duration bookingWindow,
        @Value("${app.security.rate.resend-window:PT1H}") Duration resendWindow) {
        this.jdbc=jdbc; this.tx=tx; this.clock=clock; this.enabled=enabled;
        this.emailLimit=emailLimit; this.ipLimit=ipLimit; this.bookingLimit=bookingLimit;
        this.bookingIpLimit=bookingIpLimit; this.resendLimit=resendLimit; this.maximumKeys=maximumKeys;
        this.loginWindow=loginWindow; this.bookingWindow=bookingWindow; this.resendWindow=resendWindow;
        if (Math.min(Math.min(emailLimit,ipLimit),Math.min(bookingLimit,bookingIpLimit))<1 || resendLimit<1 || maximumKeys<2
            || loginWindow.toMillis()<1 || bookingWindow.toMillis()<1 || resendWindow.toMillis()<1)
            throw new IllegalArgumentException("Rate limits and windows must be positive");
    }
    public void login(String email, String ip) {
        var buckets=new ArrayList<Bucket>();
        buckets.add(new Bucket(hash("login-ip:"+ip),ipLimit,loginWindow));
        if (email!=null && !email.isBlank()) buckets.add(new Bucket(hash("login-email:"+AccountService.normalize(email)),emailLimit,loginWindow));
        consume(buckets);
    }
    public void booking(UUID account, String ip) {
        consume(List.of(new Bucket(hash("book-account:"+account),bookingLimit,bookingWindow),
            new Bucket(hash("book-ip:"+ip),bookingIpLimit,bookingWindow)));
    }
    public void resend(UUID account) {
        consume(List.of(new Bucket(hash("resend:"+account),resendLimit,resendWindow)));
    }
    private void consume(List<Bucket> buckets) {
        if (!enabled) return;
        Long retry=tx.execute(status -> {
            jdbc.execute("select pg_advisory_xact_lock(713021001)");
            Instant now=clock.instant();
            jdbc.update("delete from api_rate_bucket where expires_at <= ?",Timestamp.from(now));
            long wait=0; int missing=0;
            Map<String,List<Long>> active=new LinkedHashMap<>();
            for (Bucket b:buckets) {
                List<String> rows=jdbc.query("select events from api_rate_bucket where bucket_key=?",(rs,n)->rs.getString(1),b.key());
                List<Long> events=new ArrayList<>();
                if (rows.isEmpty()) missing++;
                else for (String event:rows.getFirst().split(",")) {
                    long time=Long.parseLong(event);
                    if (time>now.minus(b.window()).toEpochMilli()) events.add(time);
                }
                active.put(b.key(),events);
                if (events.size()>=b.limit()) wait=Math.max(wait,events.get(events.size()-b.limit())+b.window().toMillis()-now.toEpochMilli());
            }
            if (wait>0) return (wait+999)/1000;
            Integer count=jdbc.queryForObject("select count(*) from api_rate_bucket",Integer.class);
            if (count+missing>maximumKeys) return 1L; // Fail closed, never evict an active security bucket.
            for (Bucket b:buckets) {
                List<Long> events=active.get(b.key()); events.add(now.toEpochMilli());
                String encoded=String.join(",",events.stream().map(String::valueOf).toList());
                jdbc.update("insert into api_rate_bucket(bucket_key,events,expires_at) values (?,?,?) on conflict(bucket_key) do update set events=excluded.events,expires_at=excluded.expires_at",
                    b.key(),encoded,Timestamp.from(now.plus(b.window())));
            }
            return 0L;
        });
        if (retry!=null && retry>0) throw new RateLimitException("RATE_LIMITED",retry);
    }
    static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private record Bucket(String key,int limit,Duration window) {}
}
