package vn.edu.uet.cinema.persistence.payment.gateway.sepay;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import vn.edu.uet.cinema.business.payment.PaymentGatewayErrorType;
import vn.edu.uet.cinema.business.payment.PaymentGatewayException;

/** Bearer-authenticated SePay API v2. Only relative paths on the configured sandbox host. */
final class SePayClient {
	private final RestClient http;
	private final String account;
	private final String root;

	SePayClient(RestClient http, String account) {
		this.http = http;
		this.account = account;
		this.root = "/bank-accounts/" + account;
	}

	JsonNode create(String code, long amount, long duration) {
		return send(http.post().uri(root + "/orders").contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("order_code", code, "amount", amount, "duration", duration, "with_qrcode", "1"))).path("data");
	}

	JsonNode order(String id, String code) {
		if (id != null) {
			return send(http.get().uri(root + "/orders/{id}", uuid(id))).path("data");
		}
		// A lost create response leaves no order UUID. Never create a second VA to resolve it.
		for (int page = 1; page <= 10; page++) {
			JsonNode result = send(http.get().uri(root + "/orders?per_page=100&page={page}", page));
			for (JsonNode item : result.path("data")) {
				if (code.equals(item.path("order_code").asString(""))) return item;
			}
			if (!result.path("meta").path("pagination").path("has_more").asBoolean(false)) break;
		}
		throw unavailable("ORDER_NOT_FOUND");
	}

	JsonNode incoming(String code, String va, long amount) {
		var result = send(http.get().uri("/transactions?bank_account_id={account}&q={code}&transfer_type=in",
			account, code));
		var rows = result.path("data");
		require(rows.isArray());
		if (result.path("meta").path("pagination").path("has_more").asBoolean(false)) {
			throw unavailable("INCOMPLETE_CREDITS");
		}
		// A full refund requires one unambiguous credit. Never pick the first of multiple transfers.
		JsonNode match = null;
		for (JsonNode row : rows) {
			if (!account.equals(row.path("bank_account_id").asString(""))
				|| !va.equals(row.path("va").asString("")) || !"in".equals(row.path("transfer_type").asString(""))) {
				continue;
			}
			if (match != null) throw unavailable("MULTIPLE_CREDITS");
			require(code.equals(row.path("code").asString("")) && amount == money(row, "amount_in"));
			match = row;
		}
		if (match == null) throw unavailable("NO_MATCHING_CREDIT");
		return match;
	}

	JsonNode refund(String orderId, String key, long amount) {
		return send(http.post().uri(root + "/orders/{id}/refund", uuid(orderId))
			.header("X-Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("refund_amount", amount))).path("data");
	}

	JsonNode refunds(String orderId) {
		return send(http.get().uri(root + "/refunds?order={id}", uuid(orderId))).path("data");
	}

	JsonNode refund(String id) {
		require(id.matches("[A-Za-z0-9-]{1,128}"));
		return send(http.get().uri(root + "/refunds/{id}", id)).path("data");
	}

	private JsonNode send(RestClient.RequestHeadersSpec<?> request) {
		try {
			JsonNode response = request.accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class);
			if (response == null || !"success".equals(response.path("status").asString(""))
				|| !response.hasNonNull("data")) throw unavailable("INVALID_RESPONSE");
			return response;
		} catch (RestClientResponseException ex) {
			int status = ex.getStatusCode().value();
			// Do not put response bodies, request headers or credentials in persisted errors.
			if (status == 400 || status == 401 || status == 403 || status == 422) {
				throw new PaymentGatewayException(PaymentGatewayErrorType.TERMINAL_FAILURE,
					"SEPAY_HTTP_" + status, "SePay rejected the request");
			}
			throw unavailable("HTTP_" + status);
		} catch (RestClientException | JacksonException ex) {
			throw unavailable("UNAVAILABLE");
		}
	}

	static String uuid(String value) {
		require(value != null && value.matches("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}"));
		return UUID.fromString(value).toString();
	}

	static long money(JsonNode node, String key) {
		var value = node.path(key);
		require(value.isIntegralNumber() && value.canConvertToLong() && value.asLong() >= 0);
		return value.asLong();
	}

	static void require(boolean condition) {
		if (!condition) throw unavailable("RESPONSE_MISMATCH");
	}

	static PaymentGatewayException unavailable(String code) {
		return new PaymentGatewayException(PaymentGatewayErrorType.RETRYABLE_FAILURE,
			"SEPAY_" + code, "No verified SePay response");
	}
}
