package vn.edu.uet.cinema.persistence.payment;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface PaymentAttemptEntityRepository extends JpaRepository<PaymentAttemptEntity, UUID> {

	@Query("""
		select p from PaymentAttemptEntity p
		where p.bookingId = :bookingId
		and p.status in (
			vn.edu.uet.cinema.business.payment.PaymentStatus.CREATED,
			vn.edu.uet.cinema.business.payment.PaymentStatus.PENDING,
			vn.edu.uet.cinema.business.payment.PaymentStatus.UNKNOWN,
			vn.edu.uet.cinema.business.payment.PaymentStatus.SUCCEEDED
		)
		""")
	Optional<PaymentAttemptEntity> findActiveByBookingId(UUID bookingId);

	Optional<PaymentAttemptEntity> findFirstByBookingIdOrderByCreatedAtDesc(UUID bookingId);

	Optional<PaymentAttemptEntity> findByMerchantReference(String merchantReference);

	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query(nativeQuery = true, value = """
		update payment_attempt
		set status = 'PENDING',
		    provider_reference = coalesce(:providerReference, provider_reference),
		    checkout_url = coalesce(:checkoutUrl, checkout_url),
		    checkout_expires_at = coalesce(:checkoutExpiresAt, checkout_expires_at),
		    last_error_code = null,
		    last_error_message = null,
		    updated_at = :now
		where id = :id and status in ('CREATED', 'PENDING', 'UNKNOWN')
		""")
	int markPending(UUID id, String providerReference, String checkoutUrl, Instant checkoutExpiresAt, Instant now);

	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query(nativeQuery = true, value = """
		update payment_attempt
		set status = 'UNKNOWN',
		    last_error_code = :errorCode,
		    last_error_message = :errorMessage,
		    updated_at = :now
		where id = :id and status in ('CREATED', 'PENDING')
		""")
	int markUnknown(UUID id, String errorCode, String errorMessage, Instant now);

	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query(nativeQuery = true, value = """
		update payment_attempt
		set status = :status,
		    last_error_code = :errorCode,
		    last_error_message = :errorMessage,
		    updated_at = :now
		where id = :id and status in ('CREATED', 'PENDING', 'UNKNOWN')
		""")
	int markTerminalFailure(UUID id, String status, String errorCode, String errorMessage, Instant now);

	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query(nativeQuery = true, value = """
		update payment_attempt
		set status = 'SUCCEEDED',
		    provider_transaction_id = coalesce(:providerTransactionId, provider_transaction_id),
		    provider_paid_at = coalesce(:providerPaidAt, provider_paid_at),
		    last_error_code = null,
		    last_error_message = null,
		    updated_at = :now
		where id = :id and status in ('CREATED', 'PENDING', 'UNKNOWN')
		""")
	int markSucceeded(UUID id, String providerTransactionId, Instant providerPaidAt, Instant now);

	@Query(nativeQuery = true, value = """
		select id from payment_attempt
		where status in ('CREATED', 'PENDING', 'UNKNOWN')
		  and updated_at <= :updatedBefore
		order by updated_at asc
		limit :limit
		""")
	List<UUID> findStaleAttemptIds(Instant updatedBefore, int limit);
}
