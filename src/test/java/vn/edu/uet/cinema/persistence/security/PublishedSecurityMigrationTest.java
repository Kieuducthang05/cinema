package vn.edu.uet.cinema.persistence.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.edu.uet.cinema.business.security.InvalidVerificationException;

/** Upgrade an actual published V11 database, including encrypted mail still waiting for delivery. */
@Testcontainers
class PublishedSecurityMigrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    private static final String JWT_SECRET = "legacy-test-jwt-secret-at-least-32-bytes";
    private static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");

    @org.junit.jupiter.api.Test
    void migrationCountsAlreadyActiveWindowsAndKeepsTheirHistory() {
        String schema="quota_"+UUID.randomUUID().toString().replace("-", "");
        String url=POSTGRES.getJdbcUrl();
        var source=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"currentSchema="+schema,
            POSTGRES.getUsername(),POSTGRES.getPassword());
        Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target("15").load().migrate();
        var jdbc=new JdbcTemplate(source);
        jdbc.update("insert into api_rate_bucket values ('one','1234',?),('two','5678',?)",
            Timestamp.from(NOW),Timestamp.from(NOW));
        Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).load().migrate();
        assertThat(jdbc.queryForObject("select used from api_rate_capacity", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select events from api_rate_bucket where bucket_key='one'",String.class))
            .isEqualTo("1234");
        jdbc.execute("truncate api_rate_bucket");
        assertThat(jdbc.queryForObject("select used from api_rate_capacity", Long.class)).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void upgradePreservesPublishedDataAndDeliversLegacyMail(boolean dedicatedOldKey) throws Exception {
        String schema = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
        String url = POSTGRES.getJdbcUrl();
        var source = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema,
            POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target("11").load().migrate();
        var jdbc = new JdbcTemplate(source);
        UUID verified = account(jdbc, "verified", NOW.minusSeconds(60));
        UUID pending = account(jdbc, "pending", null);
        UUID used = account(jdbc, "used", NOW.minusSeconds(30));
        UUID expired = account(jdbc, "expired", null);
        UUID booking = UUID.randomUUID(), delivery = UUID.randomUUID();
        jdbc.update("insert into hold_created(booking_id,account_id,created_at) values(?,?,?)",
            booking, pending, Timestamp.from(NOW.minusSeconds(10)));
        String token = token(1), usedToken = token(2), expiredToken = token(3);
        insertToken(jdbc, pending, token, NOW.plusSeconds(1800), null);
        insertToken(jdbc, used, usedToken, NOW.plusSeconds(1800), NOW.minusSeconds(30));
        insertToken(jdbc, expired, expiredToken, NOW.minusSeconds(1), null);
        String oldKey = dedicatedOldKey ? Base64.getEncoder().encodeToString(new byte[32]) : "";
        byte[] ciphertext = legacyEncrypt(delivery, token, oldKey);
        jdbc.update("""
            insert into email_verification_outbox
            (account_id,delivery_id,encrypted_token,expires_at,next_attempt_at,attempts,lease_id,lease_until)
            values(?,?,?,?,?,3,?,?)
            """, pending, delivery, ciphertext, Timestamp.from(NOW.plusSeconds(1800)),
            Timestamp.from(NOW.plusSeconds(60)), UUID.randomUUID(), Timestamp.from(NOW.plusSeconds(90)));

        var latest = Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).load();
        latest.migrate();
        latest.validate();
        assertThat(latest.info().current().getVersion().toString()).isEqualTo("16");
        assertThat(jdbc.queryForObject("select email_verified_at from account where id=?", Timestamp.class, verified))
            .isEqualTo(Timestamp.from(NOW.minusSeconds(60)));
        assertThat(jdbc.queryForObject("select count(*) from hold_created where booking_id=? and account_id=?",
            Integer.class, booking, pending)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select token_hash from email_verification_token where account_id=?",
            String.class, pending)).isEqualTo(HexFormat.of().formatHex(hash(token)));
        assertThat(jdbc.queryForObject("select used_at from email_verification_token where account_id=?",
            Timestamp.class, used)).isEqualTo(Timestamp.from(NOW.minusSeconds(30)));
        assertThat(jdbc.queryForObject("select attempts from verification_outbox where id=?", Integer.class, delivery))
            .isEqualTo(3);
        assertThat(jdbc.queryForObject("select lease_until from verification_outbox where id=?", Timestamp.class, delivery))
            .isEqualTo(Timestamp.from(NOW.plusSeconds(90)));
        String payload = jdbc.queryForObject("select payload from verification_outbox where id=?", String.class, delivery);
        assertThat(payload).startsWith("legacy:v1:").doesNotContain(token).doesNotContain("\n");
        assertThat(jdbc.queryForObject("select count(*) from api_rate_bucket", Integer.class)).isZero();

        var cipher = new TokenCipher("new-independent-test-outbox-key-32-bytes", JWT_SECRET, oldKey);
        assertThatThrownBy(() -> cipher.decrypt(UUID.randomUUID(), payload)).isInstanceOf(IllegalStateException.class);
        var sent = new HashMap<String, String>();
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        new VerificationOutbox(jdbc, tx, Clock.fixed(NOW, ZoneOffset.UTC), cipher, sent::put, false).dispatch();
        assertThat(sent).isEmpty(); // Keep the old lease/backoff, rather than immediately redelivering.
        Clock afterLease = Clock.fixed(NOW.plusSeconds(120), ZoneOffset.UTC);
        new VerificationOutbox(jdbc, tx, afterLease, cipher, sent::put, false).dispatch();
        assertThat(sent).containsEntry("pending@example.com", token);
        assertThat(jdbc.queryForObject("select count(*) from verification_outbox", Integer.class)).isZero();

        var verification = new JdbcEmailVerification(jdbc, afterLease, cipher, Duration.ofMinutes(30));
        tx.executeWithoutResult(status -> verification.verify(token));
        assertThat(jdbc.queryForObject("select email_verified_at is not null from account where id=?", Boolean.class, pending))
            .isTrue();
        for (String invalid : new String[] {token, usedToken, expiredToken}) {
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> verification.verify(invalid)))
                .isInstanceOf(InvalidVerificationException.class);
        }
        // New tokens/messages work on the upgraded schema, including a real DB-backed rate bucket.
        tx.executeWithoutResult(status -> verification.issue(expired));
        String newPayload = jdbc.queryForObject("select payload from verification_outbox where account_id=?", String.class, expired);
        assertThat(newPayload).doesNotStartWith("legacy:");
        assertThat(cipher.decrypt(newPayload)).hasSize(43);
        jdbc.update("insert into api_rate_bucket(bucket_key,events,expires_at) values('test','[]',?)",
            Timestamp.from(NOW.plusSeconds(600)));
        assertThat(jdbc.queryForObject("select count(*) from api_rate_bucket", Integer.class)).isEqualTo(1);
    }

    private static UUID account(JdbcTemplate jdbc, String name, Instant verified) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into account(id,email,password_hash,full_name,role,email_verified_at) values(?,?,'test-hash',?,'CUSTOMER',?)",
            id, name + "@example.com", name, verified == null ? null : Timestamp.from(verified));
        return id;
    }

    private static String token(int seed) {
        byte[] bytes = new byte[32];
        Arrays.fill(bytes, (byte) seed);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] hash(String value) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static void insertToken(JdbcTemplate jdbc, UUID account, String token, Instant expires, Instant used) throws Exception {
        jdbc.update("insert into email_verification_token(account_id,token_hash,expires_at,consumed_at) values(?,?,?,?)",
            account, hash(token), Timestamp.from(expires), used == null ? null : Timestamp.from(used));
    }

    private static byte[] legacyEncrypt(UUID delivery, String token, String dedicatedKey) throws Exception {
        byte[] key;
        if (dedicatedKey.isBlank()) {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(JWT_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            key = hmac.doFinal("cinema/email-verification/outbox/v1".getBytes(StandardCharsets.US_ASCII));
        } else {
            key = Base64.getDecoder().decode(dedicatedKey);
        }
        byte[] nonce = new byte[12];
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(delivery.toString().getBytes(StandardCharsets.US_ASCII));
        byte[] encrypted = cipher.doFinal(token.getBytes(StandardCharsets.US_ASCII));
        byte[] all = Arrays.copyOf(nonce, nonce.length + encrypted.length);
        System.arraycopy(encrypted, 0, all, nonce.length, encrypted.length);
        return all;
    }
}
