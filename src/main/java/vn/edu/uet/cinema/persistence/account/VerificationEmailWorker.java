package vn.edu.uet.cinema.persistence.account;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class VerificationEmailWorker {

	private static final Logger LOG = LoggerFactory.getLogger(VerificationEmailWorker.class);
	private static final int MAX_ATTEMPTS = 4;
	private static final int BATCH = 10;
	private final JdbcClient jdbc;
	private final ObjectProvider<VerificationEmailSender> mail;
	private final VerificationTokenCrypto crypto;
	private final Clock clock;

	VerificationEmailWorker(JdbcClient jdbc, ObjectProvider<VerificationEmailSender> mail,
		VerificationTokenCrypto crypto, Clock clock) {
		this.jdbc = jdbc;
		this.mail = mail;
		this.crypto = crypto;
		this.clock = clock;
	}

	// Scheduled outside an application transaction: each claim commits before the SMTP call.
	@Scheduled(initialDelayString = "${app.email-verification.poll-interval}",
		fixedDelayString = "${app.email-verification.poll-interval}")
	public void deliverPending() {
		OffsetDateTime now = OffsetDateTime.now(clock);
		jdbc.sql("""
			delete from email_verification_outbox where delivery_id in (
				select delivery_id from email_verification_outbox
				where expires_at <= :now or (attempts >= :maxAttempts and lease_until <= :now)
				limit 1000 for update skip locked
			)
			""").param("now", now).param("maxAttempts", MAX_ATTEMPTS).update();

		VerificationEmailSender sender = mail.getIfAvailable();
		if (sender == null) {
			return;
		}
		for (int i = 0; i < BATCH; i++) {
			Optional<Delivery> next = claim(OffsetDateTime.now(clock));
			if (next.isEmpty()) {
				return;
			}
			deliver(sender, next.get());
		}
	}

	private Optional<Delivery> claim(OffsetDateTime now) {
		UUID leaseId = UUID.randomUUID();
		return jdbc.sql("""
			with due as (
				select account_id from email_verification_outbox
				where next_attempt_at <= :now and expires_at > :now and attempts < :maxAttempts
					and (lease_until is null or lease_until <= :now)
				order by next_attempt_at limit 1 for update skip locked
			)
			update email_verification_outbox o
			set lease_until = :leaseUntil, lease_id = :leaseId, attempts = o.attempts + 1
			from due join account a on a.id = due.account_id
			where o.account_id = due.account_id
			returning o.delivery_id, o.encrypted_token, o.attempts, a.email
			""").param("now", now).param("leaseUntil", now.plusMinutes(1)).param("leaseId", leaseId)
			.param("maxAttempts", MAX_ATTEMPTS)
			.query((rs, row) -> new Delivery(rs.getObject("delivery_id", UUID.class), leaseId,
				rs.getBytes("encrypted_token"), rs.getInt("attempts"), rs.getString("email"))).optional();
	}

	private void deliver(VerificationEmailSender sender, Delivery delivery) {
		try {
			sender.send(delivery.email(), crypto.decrypt(delivery.id(), delivery.encryptedToken()));
		} catch (RuntimeException e) {
			// SMTP exceptions can contain recipient addresses or message text.
			LOG.warn("Verification mail delivery failed on attempt {}", delivery.attempts());
			if (delivery.attempts() < MAX_ATTEMPTS) {
				jdbc.sql("""
					update email_verification_outbox set next_attempt_at = :retryAt, lease_id = null, lease_until = null
					where delivery_id = :id and lease_id = :lease
					""").param("id", delivery.id()).param("lease", delivery.leaseId())
					.param("retryAt", OffsetDateTime.now(clock).plusMinutes(delivery.attempts())).update();
				return;
			}
		}
		jdbc.sql("delete from email_verification_outbox where delivery_id = :id and lease_id = :lease")
			.param("id", delivery.id()).param("lease", delivery.leaseId()).update();
	}

	private record Delivery(UUID id, UUID leaseId, byte[] encryptedToken, int attempts, String email) {
	}
}
