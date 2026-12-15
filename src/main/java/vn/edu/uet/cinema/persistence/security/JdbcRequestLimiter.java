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

/** Shared, bounded sliding windows. Lock only the account/email and IP being charged, in a stable order. */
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
    private static final String UPSERT = """
        insert into api_rate_bucket (bucket_key,events,expires_at)
        values %s
        on conflict (bucket_key) do update set events=excluded.events, expires_at=excluded.expires_at
        """;

    private void consume(List<Bucket> buckets) {
        if (!enabled) return;
        tx.executeWithoutResult(status -> {
            Bucket first = buckets.getFirst();
            Bucket last = buckets.getLast();
            // Include absent keys. A hash collision only serializes two unrelated keys.
            // The next statement must get a fresh READ COMMITTED snapshot after waiting.
            jdbc.query("""
                select pg_advisory_xact_lock(k) from (
                    select distinct k from (values (cast(? as bigint)), (cast(? as bigint))) ids(k)
                    order by k
                ) ordered
                """, (rs, row) -> 0, lockId(first), lockId(last));
            Instant now = clock.instant();
            Map<String, String> stored = new HashMap<>();
            jdbc.query("""
                select bucket_key,events from api_rate_bucket
                where bucket_key in (?,?) order by bucket_key for update
                """, rs -> { stored.put(rs.getString(1), rs.getString(2)); }, first.key(), last.key());

            long wait = 0;
            List<Object> values = new ArrayList<>(3 * buckets.size());
            for (Bucket b : buckets) {
                long cutoff = now.minus(b.window()).toEpochMilli();
                List<Long> times = new ArrayList<>();
                String encoded = stored.get(b.key());
                if (encoded != null && !encoded.isEmpty()) {
                    for (String event : encoded.split(",")) {
                        long time = Long.parseLong(event);
                        if (time > cutoff) times.add(time);
                    }
                }
                if (times.size() >= b.limit()) {
                    wait = Math.max(wait, times.get(times.size() - b.limit()) - cutoff);
                }
                times.add(now.toEpochMilli());
                values.add(b.key());
                values.add(String.join(",", times.stream().map(String::valueOf).toList()));
                values.add(Timestamp.from(now.plus(b.window())));
            }
            if (wait > 0) throw new RateLimitException("RATE_LIMITED", (wait + 999) / 1000);

            String tuples = String.join(",", Collections.nCopies(buckets.size(), "(?,?,?)"));
            jdbc.update(UPSERT.formatted(tuples), values.toArray());
            // The INSERT trigger has locked the counter until commit for new keys.
            // Existing windows never queue on the capacity row. Reclaim only expired
            // keys under pressure; on refusal both buckets and the counter roll back.
            if (stored.size() < buckets.size()) {
                long excess = jdbc.queryForObject("select used from api_rate_capacity", Long.class) - maximumKeys;
                if (excess > 0 && prune(now, 256) < excess) {
                    throw new RateLimitException("RATE_LIMITED", 1);
                }
            }
        });
    }

    private static long lockId(Bucket b) {
        return Long.parseUnsignedLong(b.key(), 0, 16, 16);
    }

    private int prune(Instant now, int batchSize) {
        return jdbc.update("""
            delete from api_rate_bucket where bucket_key in (
                select bucket_key from api_rate_bucket where expires_at <= ?
                order by expires_at limit ? for update skip locked
            )
            """, Timestamp.from(now), batchSize);
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString="${app.security.rate.cleanup-ms:30000}")
    public void cleanup() {
        if (enabled) prune(clock.instant(), 5000);
    }

    static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private record Bucket(String key,int limit,Duration window) {}
}
