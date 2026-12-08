package vn.edu.uet.cinema.persistence.payment;

import static vn.edu.uet.cinema.persistence.ConstraintViolations.hasConstraint;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;
import vn.edu.uet.cinema.business.ConflictException;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.booking.Booking;
import vn.edu.uet.cinema.business.booking.BookingRepository;
import vn.edu.uet.cinema.business.booking.BookingStatus;
import vn.edu.uet.cinema.business.payment.PaymentAttempt;
import vn.edu.uet.cinema.business.payment.PaymentNotFoundException;
import vn.edu.uet.cinema.business.payment.PaymentStatus;
import vn.edu.uet.cinema.business.payment.PaymentSummary;
import vn.edu.uet.cinema.business.payment.PaymentTransactionPort;
import vn.edu.uet.cinema.business.payment.PrepareAttemptResult;
import vn.edu.uet.cinema.business.payment.RefundRequest;

/**
 * PostgreSQL transaction adapter for B3 checkout preparation and conditional status updates.
 * Enforces global lock ordering: Showtime (FOR SHARE) -> Booking (FOR UPDATE) -> PaymentAttempt.
 */
@Component
class JpaPaymentTransactionAdapter implements PaymentTransactionPort {

	private final TransactionOperations transaction;
	private final JdbcTemplate jdbc;
	private final BookingRepository bookings;
	private final PaymentAttemptEntityRepository attempts;
	private final RefundRequestEntityRepository refunds;

	JpaPaymentTransactionAdapter(TransactionOperations transaction, JdbcTemplate jdbc, BookingRepository bookings,
		PaymentAttemptEntityRepository attempts, RefundRequestEntityRepository refunds) {
		this.transaction = transaction;
		this.jdbc = jdbc;
		this.bookings = bookings;
		this.attempts = attempts;
		this.refunds = refunds;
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

				// Global lock ordering: Showtime (FOR SHARE) -> Booking (FOR UPDATE) -> PaymentAttempt.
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
	public PaymentAttempt recordCheckoutPending(UUID attemptId, String providerReference, String checkoutUrl,
		Instant checkoutExpiresAt, Instant now) {
		Instant truncatedNow = now.truncatedTo(ChronoUnit.MICROS);
		Instant truncatedExpires = checkoutExpiresAt == null ? null : checkoutExpiresAt.truncatedTo(ChronoUnit.MICROS);
		return transaction.execute(status -> {
			attempts.markPending(attemptId, providerReference, checkoutUrl, truncatedExpires, truncatedNow);
			return attempts.findById(attemptId).orElseThrow().toDomain();
		});
	}

	@Override
	public PaymentAttempt recordCheckoutUnknown(UUID attemptId, String errorCode, String errorMessage, Instant now) {
		Instant truncatedNow = now.truncatedTo(ChronoUnit.MICROS);
		return transaction.execute(status -> {
			attempts.markUnknown(attemptId, errorCode, errorMessage, truncatedNow);
			return attempts.findById(attemptId).orElseThrow().toDomain();
		});
	}

	@Override
	public PaymentAttempt recordCheckoutFailed(UUID attemptId, String errorCode, String errorMessage, Instant now) {
		return recordTerminalFailure(attemptId, PaymentStatus.FAILED, errorCode, errorMessage, now);
	}

	@Override
	public PaymentAttempt recordCheckoutExpired(UUID attemptId, String errorCode, String errorMessage, Instant now) {
		return recordTerminalFailure(attemptId, PaymentStatus.EXPIRED, errorCode, errorMessage, now);
	}

	private PaymentAttempt recordTerminalFailure(UUID attemptId, PaymentStatus targetStatus, String errorCode,
		String errorMessage, Instant now) {
		Instant truncatedNow = now.truncatedTo(ChronoUnit.MICROS);
		return transaction.execute(status -> {
			attempts.markTerminalFailure(attemptId, targetStatus.name(), errorCode, errorMessage, truncatedNow);
			return attempts.findById(attemptId).orElseThrow().toDomain();
		});
	}

	@Override
	public PaymentSummary loadPaymentSummary(UUID customerId, UUID bookingId, Instant now) {
		return transaction.execute(status -> {
			Booking owned = bookings.findById(bookingId)
				.filter(b -> b.customerId().equals(customerId))
				.orElseThrow(() -> new NotFoundException("Booking not found"));
			PaymentAttempt attempt = attempts.findActiveByBookingId(bookingId)
				.or(() -> attempts.findFirstByBookingIdOrderByCreatedAtDesc(bookingId))
				.map(PaymentAttemptEntity::toDomain)
				.orElseThrow(() -> new PaymentNotFoundException("Payment attempt not found for booking"));
			RefundRequest refund = refunds.findByPaymentAttemptId(attempt.id())
				.map(RefundRequestEntity::toDomain)
				.orElse(null);
			return new PaymentSummary(owned.id(), owned.statusAt(now), attempt, refund, false);
		});
	}

	@Override
	public Optional<PaymentAttempt> findAttemptById(UUID attemptId) {
		return attempts.findById(attemptId).map(PaymentAttemptEntity::toDomain);
	}
}
