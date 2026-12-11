package vn.edu.uet.cinema.api.payment;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.uet.cinema.business.payment.PaymentEventOutcome;
import vn.edu.uet.cinema.business.payment.PaymentService;
import vn.edu.uet.cinema.business.payment.RawWebhookRequest;
import vn.edu.uet.cinema.business.payment.WebhookProcessingResult;

@RestController
@Tag(name = "Payments", description = "Provider-authenticated payment webhook/IPN ingestion.")
class PaymentWebhookController {

	private final PaymentService payments;
	private final Clock clock;

	PaymentWebhookController(PaymentService payments, Clock clock) {
		this.payments = payments;
		this.clock = clock;
	}

	@PostMapping("/api/payments/webhook/{provider}")
	@Operation(summary = "Receive payment provider webhook/IPN",
		description = "Public endpoint authenticated by the active provider contract (never JWT): fake HMAC on raw "
			+ "request body or SePay IPN key. Deduplicates by (provider, eventId), and applies idempotent state transitions or creates "
			+ "a full refund request on late payments. Invalid signature returns 401; malformed payload returns 400; "
			+ "unknown provider returns 404.")
	WebhookAckResponse receive(
		@Parameter(description = "Provider code (for example fake or sepay).", example = "fake")
		@PathVariable String provider,
		@RequestBody byte[] rawBody,
		@RequestHeader Map<String, String> headers
	) {
		WebhookProcessingResult result = payments.handleWebhook(
			provider, new RawWebhookRequest(provider, rawBody, headers), clock::instant);
		return new WebhookAckResponse(result.provider(), result.eventId(), result.outcome(),
			result.paymentAttemptId(), result.bookingId());
	}

	record WebhookAckResponse(
		@Schema(description = "Provider code.", example = "fake") String provider,
		@Schema(description = "Provider event identifier.", example = "evt_001") String eventId,
		@Schema(description = "Inbox processing outcome.", example = "APPLIED") PaymentEventOutcome outcome,
		@Schema(description = "Matched payment attempt ID, if found.", nullable = true) UUID attemptId,
		@Schema(description = "Matched booking ID, if found.", nullable = true) UUID bookingId
	) {
	}
}
