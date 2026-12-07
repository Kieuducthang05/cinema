package vn.edu.uet.cinema.persistence.account;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.account.EmailVerification;
import vn.edu.uet.cinema.business.account.InvalidVerificationTokenException;

@Repository
class JdbcEmailVerification implements EmailVerification {

	private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");
	private final JdbcClient jdbc;
	private final VerificationTokenCrypto crypto;
	private final EmailVerificationProperties properties;
	private final Clock clock;

	JdbcEmailVerification(JdbcClient jdbc, VerificationTokenCrypto crypto, EmailVerificationProperties properties,
		Clock clock) {
		this.jdbc = jdbc;
		this.crypto = crypto;
		this.properties = properties;
		this.clock = clock;
	}

	/** Called with the account already locked, or in the transaction that first inserted it. */
	void issue(UUID accountId) {
		OffsetDateTime now = OffsetDateTime.now(clock);
		OffsetDateTime expiresAt = now.plus(properties.ttl());
		String token = crypto.generate();
		UUID deliveryId = UUID.randomUUID();
		jdbc.sql("""
			insert into email_verification_token (account_id, token_hash, expires_at)
			values (:accountId, :hash, :expiresAt)
			on conflict (account_id) do update
			set token_hash = excluded.token_hash, expires_at = excluded.expires_at, consumed_at = null
			""").param("accountId", accountId).param("hash", crypto.hash(token))
			.param("expiresAt", expiresAt).update();
		jdbc.sql("""
			insert into email_verification_outbox (account_id, delivery_id, encrypted_token, expires_at, next_attempt_at)
			values (:accountId, :deliveryId, :payload, :expiresAt, :now)
			on conflict (account_id) do update
			set delivery_id = excluded.delivery_id, encrypted_token = excluded.encrypted_token,
				expires_at = excluded.expires_at, next_attempt_at = excluded.next_attempt_at,
				attempts = 0, lease_id = null, lease_until = null
			""").param("accountId", accountId).param("deliveryId", deliveryId)
			.param("payload", crypto.encrypt(deliveryId, token)).param("expiresAt", expiresAt).param("now", now).update();
	}

	@Override
	@Transactional
	public void verify(String token) {
		if (token == null || !TOKEN_FORMAT.matcher(token).matches()) {
			throw new InvalidVerificationTokenException();
		}
		byte[] hash = crypto.hash(token);
		UUID accountId = jdbc.sql("select account_id from email_verification_token where token_hash = :hash")
			.param("hash", hash).query(UUID.class).optional().orElseThrow(InvalidVerificationTokenException::new);
		boolean verified = lockVerificationStatus(accountId).orElseThrow(InvalidVerificationTokenException::new);
		OffsetDateTime now = OffsetDateTime.now(clock);
		if (verified || jdbc.sql("""
			update email_verification_token set consumed_at = :now
			where account_id = :accountId and token_hash = :hash and consumed_at is null and expires_at > :now
			""").param("accountId", accountId).param("hash", hash).param("now", now).update() != 1) {
			throw new InvalidVerificationTokenException();
		}
		jdbc.sql("update account set email_verified_at = :now where id = :accountId")
			.param("now", now).param("accountId", accountId).update();
		jdbc.sql("delete from email_verification_outbox where account_id = :accountId")
			.param("accountId", accountId).update();
	}

	@Override
	@Transactional
	public void resend(UUID accountId) {
		boolean verified = lockVerificationStatus(accountId)
			.orElseThrow(() -> new NotFoundException("Account not found"));
		if (!verified) {
			issue(accountId);
		}
	}

	private Optional<Boolean> lockVerificationStatus(UUID accountId) {
		return jdbc.sql("select email_verified_at is not null from account where id = :accountId for no key update")
			.param("accountId", accountId).query(Boolean.class).optional();
	}
}
