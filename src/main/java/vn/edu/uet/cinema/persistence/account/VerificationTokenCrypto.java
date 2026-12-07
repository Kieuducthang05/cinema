package vn.edu.uet.cinema.persistence.account;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

@Component
class VerificationTokenCrypto {

	private static final int NONCE_LENGTH = 12;
	private final SecureRandom random = new SecureRandom();
	private final SecretKey outboxKey;

	VerificationTokenCrypto(EmailVerificationProperties properties, SecretKey jwtKey) {
		byte[] key = properties.outboxKey().isBlank() ? deriveKey(jwtKey)
			: Base64.getDecoder().decode(properties.outboxKey());
		if (key.length != 32) {
			throw new IllegalArgumentException("EMAIL_VERIFICATION_OUTBOX_KEY must encode 32 bytes in Base64");
		}
		outboxKey = new SecretKeySpec(key, "AES");
	}

	String generate() {
		byte[] secret = new byte[32];
		random.nextBytes(secret);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
	}

	byte[] hash(String token) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is required by the Java runtime", e);
		}
	}

	byte[] encrypt(UUID deliveryId, String token) {
		byte[] nonce = new byte[NONCE_LENGTH];
		random.nextBytes(nonce);
		byte[] ciphertext = crypt(Cipher.ENCRYPT_MODE, deliveryId, nonce, token.getBytes(StandardCharsets.US_ASCII));
		return ByteBuffer.allocate(nonce.length + ciphertext.length).put(nonce).put(ciphertext).array();
	}

	String decrypt(UUID deliveryId, byte[] payload) {
		ByteBuffer buffer = ByteBuffer.wrap(payload);
		byte[] nonce = new byte[NONCE_LENGTH];
		buffer.get(nonce);
		byte[] ciphertext = new byte[buffer.remaining()];
		buffer.get(ciphertext);
		return new String(crypt(Cipher.DECRYPT_MODE, deliveryId, nonce, ciphertext), StandardCharsets.US_ASCII);
	}

	private byte[] crypt(int mode, UUID deliveryId, byte[] nonce, byte[] data) {
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(mode, outboxKey, new GCMParameterSpec(128, nonce));
			cipher.updateAAD(deliveryId.toString().getBytes(StandardCharsets.US_ASCII));
			return cipher.doFinal(data);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("Email verification payload could not be processed", e);
		}
	}

	private static byte[] deriveKey(SecretKey jwtKey) {
		try {
			Mac hmac = Mac.getInstance("HmacSHA256");
			hmac.init(jwtKey);
			return hmac.doFinal("cinema/email-verification/outbox/v1".getBytes(StandardCharsets.US_ASCII));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("HmacSHA256 is required by the Java runtime", e);
		}
	}
}
