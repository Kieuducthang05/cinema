package vn.edu.uet.cinema.api.payment;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.uet.cinema.business.booking.BookingStatus;
import vn.edu.uet.cinema.business.payment.PaymentAttempt;
import vn.edu.uet.cinema.business.payment.PaymentService;
import vn.edu.uet.cinema.business.payment.PaymentStatus;
import vn.edu.uet.cinema.business.payment.PaymentSummary;
import vn.edu.uet.cinema.business.payment.RefundReason;
import vn.edu.uet.cinema.business.payment.RefundRequest;
import vn.edu.uet.cinema.business.payment.RefundStatus;
import vn.edu.uet.cinema.config.OpenApiConfig;

@RestController
@Tag(name = "Bookings", description = "Customer-owned seat holds, payment, and booking retrieval.")
class PaymentController {

	private final PaymentService payments;
	private final Clock clock;

	PaymentController(PaymentService payments, Clock clock) {
		this.payments = payments;
		this.clock = clock;
	}

	@PostMapping("/api/bookings/{id}/payment")
	@Operation(summary = "Initiate or reuse payment for my booking",
		description = "Creates a new PaymentAttempt (201) or returns the active/succeeded attempt (200) for a booking "
			+ "owned by the authenticated customer. Missing or another customer's booking returns 404; expired/cancelled "
			+ "holds or non-payable showtimes return 409 when no active/succeeded attempt exists. Requires CUSTOMER.")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "Existing active or succeeded payment attempt reused.",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = PaymentResponse.class))),
		@ApiResponse(responseCode = "201", description = "New payment attempt created.",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = PaymentResponse.class)))
	})
	@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
	ResponseEntity<PaymentResponse> initiate(@AuthenticationPrincipal Jwt jwt,
		@Parameter(description = "Booking UUID owned by the authenticated customer.",
			example = "550e8400-e29b-41d4-a716-446655440030") @PathVariable UUID id) {
		PaymentSummary summary = payments.initiatePayment(customerId(jwt), id, clock.instant());
		HttpStatus status = summary.created() ? HttpStatus.CREATED : HttpStatus.OK;
		return ResponseEntity.status(status).body(PaymentResponse.from(summary));
	}

	@GetMapping("/api/bookings/{id}/payment")
	@Operation(summary = "Get payment status for my booking",
		description = "Returns the authoritative booking, payment attempt, and refund status (if any) for a booking "
			+ "owned by the authenticated customer, even after hold expiry. Missing or another customer's booking returns "
			+ "404; a booking with no payment attempt yet returns 404 with code PAYMENT_NOT_FOUND. Requires CUSTOMER.")
	@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
	PaymentResponse get(@AuthenticationPrincipal Jwt jwt,
		@Parameter(description = "Booking UUID owned by the authenticated customer.",
			example = "550e8400-e29b-41d4-a716-446655440030") @PathVariable UUID id) {
		return PaymentResponse.from(payments.getPayment(customerId(jwt), id, clock.instant()));
	}

	private static UUID customerId(Jwt jwt) {
		return UUID.fromString(jwt.getSubject());
	}

	record PaymentResponse(
		@Schema(description = "Booking identifier.", example = "550e8400-e29b-41d4-a716-446655440030") UUID bookingId,
		@Schema(description = "Authoritative booking status.", example = "PENDING") BookingStatus bookingStatus,
		@Schema(description = "Payment attempt identifier.", example = "660e8400-e29b-41d4-a716-446655440001")
		UUID attemptId,
		@Schema(description = "Payment provider code.", example = "fake") String provider,
		@Schema(description = "Internal merchant reference.", example = "CIN-660e8400-e29b-41d4-a716-446655440001")
		String merchantReference,
		@Schema(description = "Payment attempt status.", example = "PENDING") PaymentStatus paymentStatus,
		@Schema(description = "Server-calculated amount in integer VND.", example = "220000") long amount,
		@Schema(description = "Currency code.", example = "VND") String currency,
		@Schema(description = "Hosted checkout URL, nullable when not yet issued or failed.",
			example = "http://localhost:8080/fake-checkout/CIN-660e8400-e29b-41d4-a716-446655440001",
			nullable = true) String checkoutUrl,
		@Schema(description = "Refund summary if a refund has been requested; otherwise null.", nullable = true)
		RefundSummaryResponse refund
	) {

		static PaymentResponse from(PaymentSummary summary) {
			PaymentAttempt attempt = summary.attempt();
			return new PaymentResponse(
				summary.bookingId(),
				summary.bookingStatus(),
				attempt.id(),
				attempt.provider(),
				attempt.merchantReference(),
				attempt.status(),
				attempt.amount(),
				attempt.currency(),
				attempt.checkoutUrl(),
				RefundSummaryResponse.from(summary.refund()));
		}
	}

	record RefundSummaryResponse(
		@Schema(description = "Refund request identifier.", example = "770e8400-e29b-41d4-a716-446655440099")
		UUID refundId,
		@Schema(description = "Refund request status.", example = "REQUESTED") RefundStatus status,
		@Schema(description = "Full refund amount in integer VND.", example = "220000") long amount,
		@Schema(description = "Refund reason.", example = "SHOWTIME_CANCELLED") RefundReason reason
	) {

		static RefundSummaryResponse from(RefundRequest refund) {
			if (refund == null) {
				return null;
			}
			return new RefundSummaryResponse(refund.id(), refund.status(), refund.amount(), refund.reason());
		}
	}
}
