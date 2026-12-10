package vn.edu.uet.cinema.persistence.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Encrypts new messages and reads pending messages migrated from the published V11 outbox. */
@Component
public class TokenCipher {
    private static final String LEGACY_PREFIX = "legacy:v1:";
    private final SecretKeySpec key;
    private final SecretKeySpec legacyKey;
    private final SecureRandom random = new SecureRandom();

    public TokenCipher(String secret) {
        this(secret, secret, "");
    }

    @Autowired
    public TokenCipher(@Value("${app.email.outbox-key:${app.jwt.secret}}") String secret,
        @Value("${app.jwt.secret}") String jwtSecret,
        @Value("${app.email.legacy-outbox-key:${EMAIL_VERIFICATION_OUTBOX_KEY:}}") String legacySecret) {
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("Outbox key must be at least 32 bytes");
        }
        key = new SecretKeySpec(HexFormat.of().parseHex(JdbcRequestLimiter.hash("email-outbox:" + secret)), "AES");
        try {
            byte[] oldKey;
            if (legacySecret.isBlank()) {
                Mac hmac = Mac.getInstance("HmacSHA256");
                hmac.init(new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                oldKey = hmac.doFinal("cinema/email-verification/outbox/v1".getBytes(StandardCharsets.US_ASCII));
            } else {
                oldKey = Base64.getDecoder().decode(legacySecret);
            }
            if (oldKey.length != 32) {
                throw new IllegalArgumentException("Legacy outbox key must encode 32 bytes in Base64");
            }
            legacyKey = new SecretKeySpec(oldKey, "AES");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot initialize verification encryption");
        }
    }

    public String encrypt(String token) {
        byte[] iv = new byte[12];
        random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] payload = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
            byte[] all = Arrays.copyOf(iv, iv.length + payload.length);
            System.arraycopy(payload, 0, all, iv.length, payload.length);
            return Base64.getEncoder().encodeToString(all);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot encrypt verification message");
        }
    }

    public String decrypt(String value) {
        return decryptPayload(value, key, null);
    }

    public String decrypt(UUID deliveryId, String value) {
        if (value.startsWith(LEGACY_PREFIX)) {
            return decryptPayload(value.substring(LEGACY_PREFIX.length()), legacyKey, deliveryId);
        }
        return decrypt(value);
    }

    private String decryptPayload(String value, SecretKeySpec encryptionKey, UUID deliveryId) {
        try {
            byte[] all = Base64.getDecoder().decode(value);
            if (all.length < 28) {
                throw new IllegalArgumentException();
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey, new GCMParameterSpec(128, Arrays.copyOf(all, 12)));
            if (deliveryId != null) {
                cipher.updateAAD(deliveryId.toString().getBytes(StandardCharsets.US_ASCII));
            }
            return new String(cipher.doFinal(Arrays.copyOfRange(all, 12, all.length)), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // Provider exceptions may contain sensitive input; keep the public message generic.
            throw new IllegalStateException("Cannot decrypt verification message");
        }
    }
}
