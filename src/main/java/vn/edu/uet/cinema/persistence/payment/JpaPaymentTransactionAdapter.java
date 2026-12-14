package vn.edu.uet.cinema.persistence.payment;

import static vn.edu.uet.cinema.persistence.ConstraintViolations.hasConstraint;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;
import vn.edu.uet.cinema.business.ConflictException;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.booking.Booking;
import vn.edu.uet.cinema.business.booking.BookingRepository;
import vn.edu.uet.cinema.business.booking.BookingStatus;
import vn.edu.uet.cinema.business.payment.CheckoutSession;
import vn.edu.uet.cinema.business.payment.PaymentAttempt;
import vn.edu.uet.cinema.business.payment.PaymentEventOutcome;
import vn.edu.uet.cinema.business.payment.PaymentNotFoundException;
import vn.edu.uet.cinema.business.payment.PaymentStatus;
import vn.edu.uet.cinema.business.payment.PaymentSummary;
import vn.edu.uet.cinema.business.payment.PaymentTransactionPort;
import vn.edu.uet.cinema.business.payment.PrepareAttemptResult;
import vn.edu.uet.cinema.business.payment.ProviderPaymentStatus;
import vn.edu.uet.cinema.business.payment.RefundReason;
import vn.edu.uet.cinema.business.payment.RefundRequest;
import vn.edu.uet.cinema.business.payment.VerifiedPaymentNotification;
import vn.edu.uet.cinema.business.payment.WebhookProcessingResult;
import vn.edu.uet.cinema.persistence.payment.cache.PaymentStatusCache;

/**
 * PostgreSQL transaction adapter for B3/B4 payment operations.
 * Enforces global lock ordering: Showtime (FOR SHARE) -> Booking (FOR UPDATE) -> PaymentAttempt (FOR UPDATE).
 */
@Component
class JpaPaymentTransactionAdapter implements PaymentTransactionPort {

	private final TransactionOperations transaction;
	private final JdbcTemplate jdbc;
	private final BookingRepository bookings;
	private final PaymentAttemptEntityRepository attempts;
	private final PaymentEventEntityRepository events;
	private final RefundRequestEntityRepository refunds;
	private final PaymentStatusCache cache;

	JpaPaymentTransactionAdapter(TransactionOperations transaction, JdbcTemplate jdbc, BookingRepository bookings,
		PaymentAttemptEntityRepository attempts, PaymentEventEntityRepository events,
		RefundRequestEntityRepository refunds, PaymentStatusCache cache) {
		this.transaction = transaction;
		this.jdbc = jdbc;
		this.bookings = bookings;
		this.attempts = attempts;
		this.events = events;
		this.refunds = refunds;
		this.cache = cache;
	}

	@Override
	public PrepareAttemptResult prepareAttempt(UUID customerId, UUID bookingId, String provider, Instant now) {
		try {
			return transaction.execute(status -> {
				Booking owned = bookings.findById(bookingId)
					.filter(b -> b.customerId().equals(customerId))
					.orElseThrow(() -> new NotFoundException("Booking not found"));

				Optional<PaymentAttempt> existing = attempts.findActiveByBookingId(bookingId)
					.map(PaymentAttemptEntity::toDomain);
				if (existing.isPresent()) {
					return new PrepareAttemptResult(owned, existing.get(), false);
				}

				List<Map<String, Object>> showtimeRows = jdbc.queryForList(
					"select status, starts_at from showtime where id = ? for share",
					owned.showtimeId());
				if (showtimeRows.isEmpty()) {
					throw new ConflictException("Showtime no longer exists");
				}
				String showtimeStatus = (String) showtimeRows.get(0).get("status");
				Instant startsAt = ((Timestamp) showtimeRows.get(0).get("starts_at")).toInstant();
				if ("CANCELLED".equals(showtimeStatus)) {
					throw new ConflictException("Showtime is Cancelled");
				}
				if (!now.isBefore(startsAt)) {
					throw new ConflictException("Showtime has already started");
				}

				jdbc.queryForList("select id from booking where id = ? for update", bookingId);

				Optional<PaymentAttempt> lockedExisting = attempts.findActiveByBookingId(bookingId)
					.map(PaymentAttemptEntity::toDomain);
				if (lockedExisting.isPresent()) {
					Booking refreshed = bookings.findById(bookingId).orElse(owned);
					return new PrepareAttemptResult(refreshed, lockedExisting.get(), false);
				}

				Booking lockedBooking = bookings.findById(bookingId)
					.filter(b -> b.customerId().equals(customerId))
					.orElseThrow(() -> new NotFoundException("Booking not found"));
				BookingStatus currentStatus = lockedBooking.statusAt(now);
				if (currentStatus != BookingStatus.PENDING) {
					throw new ConflictException("Booking is " + currentStatus + ", only a Pending Booking can be paid");
				}

				UUID attemptId = UUID.randomUUID();
				Instant truncatedNow = now.truncatedTo(ChronoUnit.MICROS);
				PaymentAttempt created = new PaymentAttempt(
					attemptId,
					bookingId,
					provider,
					"CIN-" + attemptId,
					null,
					null,
					PaymentStatus.CREATED,
					lockedBooking.totalPrice(),
					"VND",
					null,
					null,
					null,
					null,
					null,
					truncatedNow,
					truncatedNow);
				PaymentAttempt saved = attempts.saveAndFlush(PaymentAttemptEntity.from(created)).toDomain();
				cache.evict(bookingId);
				return new PrepareAttemptResult(lockedBooking, saved, true);
			});
		} catch (DataIntegrityViolationException e) {
			if (hasConstraint(e, "uq_payment_attempt_booking_active")) {
				return transaction.execute(status -> {
					Booking owned = bookings.findById(bookingId)
						.filter(b -> b.customerId().equals(customerId))
						.orElseThrow(() -> new NotFoundException("Booking not found"));
					PaymentAttempt winner = attempts.findActiveByBookingId(bookingId)
						.map(PaymentAttemptEntity::toDomain)
						.orElseThrow(() -> new ConflictException("Payment attempt is being processed, please retry"));
					return new PrepareAttemptResult(owned, winner, false);
				});
			}
			throw e;
		}
	}

	@Override
	public Optional<Instant> prepareCheckoutDispatch(PaymentAttempt attempt, boolean replay, Instant now) {
		Optional<Instant> deadline = transaction.execute(tx -> {
			if (!replay) {
				// Only the winner may send the first request. From commit onward delivery is uncertain.
				int claimed = jdbc.update("""
					update payment_attempt set status = 'UNKNOWN', updated_at = ?
					where id = ? and provider = ? and status = 'CREATED'
					""", Timestamp.from(now), attempt.id(), attempt.provider());
				if (claimed == 0) {
					return Optional.empty();
				}
			}
			List<Instant> deadlines = jdbc.query("""
				select least(b.expires_at, s.starts_at) as deadline
				from payment_attempt p join booking b on b.id = p.booking_id join showtime s on s.id = b.showtime_id
				where p.id = ? and p.provider = ? and p.status in ('UNKNOWN', 'PENDING') and p.checkout_url is null
				  and b.status = 'PENDING' and s.status = 'SCHEDULED' and least(b.expires_at, s.starts_at) > ?
				""", (rs, row) -> rs.getTimestamp("deadline").toInstant(), attempt.id(), attempt.provider(), Timestamp.from(now));
			if (!replay && deadlines.isEmpty()) {
				attempts.markTerminalFailure(attempt.id(), "EXPIRED", "CHECKOUT_CLOSED", "Hold is no longer payable", now);
			}
			return deadlines.stream().findFirst();
		});
		if (!replay) {
			cache.evict(attempt.bookingId());
		}
		return deadline;
	}

	@Override
	public Optional<byte[]> findCheckoutQr(UUID customerId, UUID bookingId, Instant now) {
		return jdbc.query("""
			select p.checkout_qr from payment_attempt p
			join booking b on b.id = p.booking_id join showtime s on s.id = b.showtime_id
			where b.customer_id = ? and b.id = ? and p.checkout_qr is not null
			  and p.status = 'PENDING' and b.status = 'PENDING' and s.status = 'SCHEDULED'
			  and least(b.expires_at, s.starts_at, p.checkout_expires_at) > ?
			""", (rs, row) -> rs.getBytes(1), customerId, bookingId, Timestamp.from(now)).stream().findFirst();
	}

	@Override
	public PaymentAttempt recordCheckoutPending(UUID attemptId, CheckoutSession checkout, Instant now) {
		PaymentAttempt updated = transaction.execute(status -> {
			attempts.markPending(attemptId, checkout.providerReference(), checkout.checkoutUrl(),
				checkout.checkoutExpiresAt().truncatedTo(ChronoUnit.MICROS), checkout.virtualAccount(),
				checkout.qrCode(), now.truncatedTo(ChronoUnit.MICROS));
			return attempts.findById(attemptId).orElseThrow().toDomain();
		});
		cache.evict(updated.bookingId());
		return updated;
	}

	@Override
	public PaymentAttempt recordCheckoutUnknown(UUID attemptId, String errorCode, String errorMessage, Instant now) {
		Instant truncatedNow = now.truncatedTo(ChronoUnit.MICROS);
		PaymentAttempt updated = transaction.execute(status -> {
			attempts.markUnknown(attemptId, errorCode, errorMessage, truncatedNow);
			return attempts.findById(attemptId).orElseThrow().toDomain();
		});
		cache.evict(updated.bookingId());
		return updated;
	}

	@Override
	public PaymentAttempt recordCheckoutFailed(UUID attemptId, String errorCode, String errorMessage, Instant now) {
		Instant truncatedNow = now.truncatedTo(ChronoUnit.MICROS);
		PaymentAttempt updated = transaction.execute(status -> {
			attempts.markTerminalFailure(attemptId, "FAILED", errorCode, errorMessage, truncatedNow);
			return attempts.findById(attemptId).orElseThrow().toDomain();
		});
		cache.evict(updated.bookingId());
		return updated;
	}

	@Override
	public PaymentSummary loadPaymentSummary(UUID customerId, UUID bookingId, Instant now) {
		return transaction.execute(status -> {
			Booking owned = bookings.findById(bookingId)
				.filter(b -> b.customerId().equals(customerId))
				.orElseThrow(() -> new NotFoundException("Booking not found"));
			BookingStatus currentStatus = owned.statusAt(now);
			Optional<PaymentSummary> cached = cache.get(bookingId);
			if (cached.isPresent()) {
				PaymentSummary hit = cached.get();
				return new PaymentSummary(owned.id(), currentStatus, hit.attempt(), hit.refund(), false);
			}
			PaymentAttempt attempt = attempts.findActiveByBookingId(bookingId)
				.or(() -> attempts.findFirstByBookingIdOrderByCreatedAtDesc(bookingId))
				.map(PaymentAttemptEntity::toDomain)
				.orElseThrow(() -> new PaymentNotFoundException("Payment attempt not found for booking"));
			RefundRequest refund = refunds.findByPaymentAttemptId(attempt.id())
				.map(RefundRequestEntity::toDomain)
				.orElse(null);
			PaymentSummary summary = new PaymentSummary(owned.id(), currentStatus, attempt, refund, false);
			cache.put(bookingId, summary);
			return summary;
		});
	}

	@Override
	public Optional<PaymentAttempt> findAttemptByReference(String reference) {
		return attempts.findByMerchantReference(reference).map(PaymentAttemptEntity::toDomain);
	}

	@Override
	public Optional<PaymentAttempt> findAttemptById(UUID attemptId) {
		return attempts.findById(attemptId).map(PaymentAttemptEntity::toDomain);
	}

	@Override
	public WebhookProcessingResult applyWebhookNotification(VerifiedPaymentNotification notification,
		Supplier<Instant> nowSupplier) {
		return transaction.execute(txStatus -> {
			var previous = events.findByProviderAndEventId(notification.provider(), notification.eventId());
			if (previous.isPresent()) {
				return new WebhookProcessingResult(notification.provider(), notification.eventId(),
					replayOutcome(previous.get()), null, null);
			}

			Optional<UUID> unlockedAttempt = attempts.findIdByMerchantReference(notification.merchantReference());
			if (unlockedAttempt.isEmpty()) {
				Instant now = nowSupplier.get().truncatedTo(ChronoUnit.MICROS);
				PaymentEventOutcome outcome = insertEvent(notification, null, PaymentEventOutcome.REJECTED, now);
				return new WebhookProcessingResult(notification.provider(), notification.eventId(), outcome, null, null);
			}

			UUID attemptId = unlockedAttempt.get();
			UUID bookingId = jdbc.queryForObject("select booking_id from payment_attempt where id = ?", UUID.class, attemptId);
			UUID showtimeId = jdbc.queryForObject(
				"select showtime_id from booking where id = ?", UUID.class, bookingId);

			// Global lock ordering: Showtime (FOR SHARE) -> Booking (FOR UPDATE) -> PaymentAttempt (FOR UPDATE)
			Map<String, Object> showtimeRow = jdbc.queryForMap(
				"select status, starts_at from showtime where id = ? for share", showtimeId);
			Map<String, Object> bookingRow = jdbc.queryForMap(
				"select status, expires_at from booking where id = ? for update", bookingId);
			jdbc.queryForMap("select id from payment_attempt where id = ? for update", attemptId);

			previous = events.findByProviderAndEventId(notification.provider(), notification.eventId());
			if (previous.isPresent()) {
				return new WebhookProcessingResult(notification.provider(), notification.eventId(),
					replayOutcome(previous.get()), attemptId, bookingId);
			}

			Instant now = nowSupplier.get().truncatedTo(ChronoUnit.MICROS);
			PaymentAttempt attempt = attempts.findById(attemptId).orElseThrow().toDomain();

			if (!matchesAttempt(attempt, notification)) {
				PaymentEventOutcome outcome = insertEvent(notification, attemptId,
					PaymentEventOutcome.MISMATCH_REVIEW, now);
				return new WebhookProcessingResult(notification.provider(), notification.eventId(),
					outcome, attemptId, bookingId);
			}

			if (attempt.status().isTerminal()) {
				PaymentEventOutcome outcome = insertEvent(notification, attemptId,
					PaymentEventOutcome.IGNORED_STALE, now);
				return new WebhookProcessingResult(notification.provider(), notification.eventId(),
					outcome, attemptId, bookingId);
			}

			applyTransition(
				attempt,
				notification.normalizedStatus(),
				notification.providerReference(),
				null,
				notification.providerTransactionId(),
				notification.providerOccurredAt(),
				null,
				null,
				showtimeRow,
				bookingRow,
				now);

			PaymentEventOutcome outcome = insertEvent(notification, attemptId, PaymentEventOutcome.APPLIED, now);
			cache.evict(bookingId);
			return new WebhookProcessingResult(notification.provider(), notification.eventId(),
				outcome, attemptId, bookingId);
		});
	}

	@Override
	public PaymentAttempt applyProviderQueryStatus(UUID attemptId, ProviderPaymentStatus queried,
		Supplier<Instant> nowSupplier) {
		return transaction.execute(txStatus -> {
			// Load the entity for the first time after taking the locks. A pre-lock JPA entity can be stale.
			UUID bookingId = jdbc.queryForObject("select booking_id from payment_attempt where id = ?", UUID.class, attemptId);
			UUID showtimeId = jdbc.queryForObject("select showtime_id from booking where id = ?", UUID.class, bookingId);

			Map<String, Object> showtimeRow = jdbc.queryForMap(
				"select status, starts_at from showtime where id = ? for share", showtimeId);
			Map<String, Object> bookingRow = jdbc.queryForMap(
				"select status, expires_at from booking where id = ? for update", bookingId);
			jdbc.queryForMap("select id from payment_attempt where id = ? for update", attemptId);

			Instant now = nowSupplier.get().truncatedTo(ChronoUnit.MICROS);
			PaymentAttempt attempt = attempts.findById(attemptId).orElseThrow().toDomain();
			if (attempt.status().isTerminal()) {
				return attempt;
			}

			boolean unconfirmed = queried.normalizedStatus() == PaymentStatus.UNKNOWN;
			if (unconfirmed || !attempt.merchantReference().equals(queried.merchantReference())
				|| !attempt.provider().equalsIgnoreCase(queried.provider()) || attempt.amount() != queried.amount()
				|| (attempt.providerReference() != null && !attempt.providerReference().equals(queried.providerReference()))
				|| !attempt.currency().equalsIgnoreCase(queried.currency())) {
				jdbc.update("""
					update payment_attempt set updated_at = ?, last_error_code = ?, last_error_message = ?
					where id = ?
					""", Timestamp.from(now), unconfirmed ? queried.rawCode() : "QUERY_MISMATCH",
					unconfirmed ? "Payment query inconclusive" : "Payment query does not match order", attemptId);
				return attempt;
			}

			applyTransition(
				attempt,
				queried.normalizedStatus(),
				queried.providerReference(),
				queried.virtualAccount(),
				queried.providerTransactionId(),
				queried.providerPaidAt(),
				queried.rawCode(),
				queried.rawMessage(),
				showtimeRow,
				bookingRow,
				now);

			PaymentAttempt updated = attempts.findById(attemptId).orElseThrow().toDomain();
			cache.evict(bookingId);
			return updated;
		});
	}

	@Override
	public List<UUID> findStaleAttemptIds(String provider, Instant updatedBefore, int limit) {
		return attempts.findStaleAttemptIds(provider, updatedBefore.truncatedTo(ChronoUnit.MICROS), limit);
	}

	private void applyTransition(
		PaymentAttempt attempt,
		PaymentStatus targetStatus,
		String providerReference,
		String virtualAccount,
		String providerTransactionId,
		Instant providerPaidAt,
		String errorCode,
		String errorMessage,
		Map<String, Object> showtimeRow,
		Map<String, Object> bookingRow,
		Instant now
	) {
		switch (targetStatus) {
			case SUCCEEDED -> {
				attempts.markSucceeded(attempt.id(), providerReference, providerTransactionId,
					providerPaidAt == null ? now : providerPaidAt.truncatedTo(ChronoUnit.MICROS), now);
				confirmOrCreateRefund(attempt, showtimeRow, bookingRow, now);
			}
			case FAILED, EXPIRED -> attempts.markTerminalFailure(
				attempt.id(), targetStatus.name(), errorCode, errorMessage, now);
			case PENDING -> attempts.markPending(
				attempt.id(), providerReference, null, null, virtualAccount, null, now);
			case CREATED, UNKNOWN -> {
				// No forward state transition
			}
		}
	}

	private void confirmOrCreateRefund(PaymentAttempt attempt, Map<String, Object> showtimeRow,
		Map<String, Object> bookingRow, Instant now) {
		String showtimeStatus = (String) showtimeRow.get("status");
		Instant startsAt = ((Timestamp) showtimeRow.get("starts_at")).toInstant();
		String bookingStatus = (String) bookingRow.get("status");
		Instant expiresAt = ((Timestamp) bookingRow.get("expires_at")).toInstant();

		boolean showtimeEligible = "SCHEDULED".equals(showtimeStatus) && now.isBefore(startsAt);
		boolean holdEligible = "PENDING".equals(bookingStatus) && now.isBefore(expiresAt);

		Integer itemCount = jdbc.queryForObject(
			"select count(*) from booking_item where booking_id = ?", Integer.class, attempt.bookingId());
		Integer heldCount = jdbc.queryForObject(
			"select count(*) from booked_seat where booking_id = ?", Integer.class, attempt.bookingId());
		boolean seatsStillHeld = itemCount != null && itemCount > 0 && itemCount.equals(heldCount);

		if (showtimeEligible && holdEligible && seatsStillHeld) {
			int updated = jdbc.update(
				"update booking set status = 'CONFIRMED' where id = ? and status = 'PENDING' and expires_at > ?",
				attempt.bookingId(), Timestamp.from(now));
			if (updated == 1) {
				return;
			}
		}

		// Late payment or cancelled showtime/booking: preserve seat ownership of others, release only our own seats.
		if ("PENDING".equals(bookingStatus)) {
			String nextBookingStatus = "CANCELLED".equals(showtimeStatus) ? "CANCELLED" : "EXPIRED";
			jdbc.update("update booking set status = ? where id = ? and status = 'PENDING'",
				nextBookingStatus, attempt.bookingId());
			jdbc.update("delete from booked_seat where booking_id = ?", attempt.bookingId());
		}

		RefundReason reason = "CANCELLED".equals(showtimeStatus)
			? RefundReason.SHOWTIME_CANCELLED
			: RefundReason.LATE_PAYMENT;
		jdbc.update("""
			insert into refund_request (
				id, booking_id, payment_attempt_id, provider, idempotency_key,
				amount, currency, reason, status, attempt_count, next_attempt_at,
				created_at, updated_at
			) values (?, ?, ?, ?, ?, ?, ?, ?, 'REQUESTED', 0, ?, ?, ?)
			on conflict (payment_attempt_id) do nothing
			""",
			UUID.randomUUID(),
			attempt.bookingId(),
			attempt.id(),
			attempt.provider(),
			"refund-" + attempt.id(),
			attempt.amount(),
			attempt.currency(),
			reason.name(),
			Timestamp.from(now),
			Timestamp.from(now),
			Timestamp.from(now));
	}

	private static boolean matchesAttempt(PaymentAttempt attempt, VerifiedPaymentNotification notification) {
		if (!attempt.provider().equalsIgnoreCase(notification.provider())) {
			return false;
		}
		if (attempt.amount() != notification.amount()) {
			return false;
		}
		if (!attempt.currency().equalsIgnoreCase(notification.currency())) {
			return false;
		}
		if (attempt.providerReference() != null && notification.providerReference() != null
			&& !attempt.providerReference().equals(notification.providerReference())) {
			return false;
		}
		return true;
	}

	// A repeated invalid notification must never be acknowledged as an already confirmed order.
	private static PaymentEventOutcome replayOutcome(PaymentEventEntity event) {
		return switch (event.toDomain().processingOutcome()) {
			case REJECTED -> PaymentEventOutcome.REJECTED;
			case MISMATCH_REVIEW -> PaymentEventOutcome.MISMATCH_REVIEW;
			default -> PaymentEventOutcome.IGNORED_DUPLICATE;
		};
	}

	private PaymentEventOutcome insertEvent(VerifiedPaymentNotification notification, UUID attemptId,
		PaymentEventOutcome outcome, Instant now) {
		int inserted = events.insertIfAbsent(
			UUID.randomUUID(),
			notification.provider(),
			notification.eventId(),
			attemptId,
			notification.merchantReference(),
			notification.providerTransactionId(),
			notification.normalizedStatus().name(),
			outcome.name(),
			notification.sanitizedPayload(),
			now,
			now);
		return inserted == 1 ? outcome : PaymentEventOutcome.IGNORED_DUPLICATE;
	}
}
