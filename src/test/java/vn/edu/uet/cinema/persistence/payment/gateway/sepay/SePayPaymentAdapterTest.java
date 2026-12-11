package vn.edu.uet.cinema.persistence.payment.gateway.sepay;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.payment.*;

class SePayPaymentAdapterTest {
    private static final String CHECKOUT="https://pay-sandbox.sepay.vn", API="https://pgapi-sandbox.sepay.vn";
    private static final Instant NOW=Instant.parse("2026-12-11T10:00:00Z");
    private MockRestServiceServer forms, queries;
    private SePayPaymentAdapter adapter;
    @BeforeEach void setUp() {
        var form=RestClient.builder().baseUrl(CHECKOUT);
        var api=RestClient.builder().baseUrl(API).defaultHeaders(h->h.setBasicAuth("merchant","api-key"));
        forms=MockRestServiceServer.bindTo(form).build(); queries=MockRestServiceServer.bindTo(api).build();
        adapter=new SePayPaymentAdapter(Clock.fixed(NOW,ZoneOffset.UTC),"merchant","api-key","independent-ipn-key",
            form.build(),api.build(),new ObjectMapper(),CHECKOUT);
    }
    @Test void checkoutPostsSignedFormAndExtractsTheHostedRedirect() {
        forms.expect(requestTo(CHECKOUT+"/v1/checkout/init")).andExpect(method(HttpMethod.POST))
            .andExpect(headerDoesNotExist("Authorization"))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("order_amount=100000&merchant=merchant&currency=VND&operation=PURCHASE")))
            .andRespond(withStatus(HttpStatus.FOUND).header("Location",CHECKOUT+"/v1/checkout?order_id=PAY1&signature=signed"));
        var result=adapter.createCheckout(command());
        assertThat(result.providerReference()).isEqualTo("PAY1");
        assertThat(result.checkoutUrl()).startsWith(CHECKOUT+"/v1/checkout?"); forms.verify();
    }
    @Test void canonicalSignatureIsBase64AndIndependentOfInputMapOrder() {
        // Independent known vector, HMAC-SHA256(key, "order_amount=100000,merchant=M,currency=VND,operation=PURCHASE").
        var fields=Map.of("operation","PURCHASE","currency","VND","merchant","M","order_amount","100000","lang","vi","customer_id","0");
        assertThat(SePayPaymentAdapter.signForm(fields,"key")).isEqualTo("p+yWYziK6LEi48i5hZaT8+xYghfAqIG0U7xAq06t0wM=");
    }
    @Test void checkoutDoesNotTrustCrossHostRedirectsOr429AsTerminalRejection() {
        forms.expect(anything()).andRespond(withStatus(HttpStatus.FOUND).header("Location","https://attacker.example/v1/checkout"));
        assertThatThrownBy(()->adapter.createCheckout(command())).isInstanceOf(PaymentGatewayException.class);
        forms.verify(); forms.reset(); forms.expect(anything()).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertThatThrownBy(()->adapter.createCheckout(command())).isInstanceOfSatisfying(PaymentGatewayException.class,
            ex->assertThat(ex.errorType()).isEqualTo(PaymentGatewayErrorType.RETRYABLE_FAILURE)); forms.verify();
    }
    @Test void queryUsesBasicAuthAndInvoiceNumberAndNestedDecimalAmounts() {
        queries.expect(requestTo(API+"/v1/order/detail/CIN-1")).andExpect(header("Authorization","Basic bWVyY2hhbnQ6YXBpLWtleQ=="))
            .andRespond(withSuccess("""
                {"data":{"order_id":"PAY1","order_invoice_number":"CIN-1","order_status":"CAPTURED",
                 "order_amount":"100000.00","order_currency":"VND","transactions":[{"id":"tx1",
                 "transaction_type":"PAYMENT","transaction_status":"APPROVED","transaction_amount":"100000","transaction_currency":"VND"}]}}
                """,MediaType.APPLICATION_JSON));
        var status=adapter.queryPayment("CIN-1",null);
        assertThat(status.normalizedStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(status.providerTransactionId()).isEqualTo("tx1"); assertThat(status.amount()).isEqualTo(100000); queries.verify();
    }
    @Test void query404KeepsUnknownToPreventASecondCharge() {
        queries.expect(anything()).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(adapter.queryPayment("CIN-1",null).normalizedStatus()).isEqualTo(PaymentStatus.UNKNOWN); queries.verify();
    }
    @Test void actualIpnUsesIndependentKeyAndStableDedupIdWithoutCardData() {
        var first=adapter.verifyAndParseWebhook(ipn(payload("100000.00"),"independent-ipn-key"));
        var retry=adapter.verifyAndParseWebhook(ipn(payload("100000.00").replace("1234","9999"),"independent-ipn-key"));
        assertThat(first.eventId()).isEqualTo(retry.eventId());
        assertThat(first.amount()).isEqualTo(100000); assertThat(first.normalizedStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(first.sanitizedPayload()).doesNotContain("4111","independent-ipn-key","card");
        assertThatThrownBy(()->adapter.verifyAndParseWebhook(ipn(payload("100000"),"api-key"))).isInstanceOf(InvalidWebhookSignatureException.class);
        assertThatThrownBy(()->adapter.verifyAndParseWebhook(ipn(payload("100000.01"),"independent-ipn-key"))).isInstanceOf(PaymentGatewayException.class);
    }
    @Test void voidNotificationNeverConfirmsPayment() {
        String body=payload("100000").replace("ORDER_PAID","TRANSACTION_VOID");
        assertThat(adapter.verifyAndParseWebhook(ipn(body,"independent-ipn-key")).normalizedStatus()).isEqualTo(PaymentStatus.UNKNOWN);
    }
    @Test void undocumentedRefundEndpointIsNeverCalledOrReportedSucceeded() {
        var result=adapter.requestRefund(new RefundCommand(UUID.randomUUID(),"refund-1","CIN-1","tx1",100000,"VND",RefundReason.LATE_PAYMENT));
        assertThat(result.normalizedStatus()).isEqualTo(RefundStatus.FAILED);
        assertThat(result.retryable()).isFalse(); assertThat(result.rawCode()).contains("MANUAL_REVIEW"); forms.verify(); queries.verify();
    }
    private CreateCheckoutCommand command() { return new CreateCheckoutCommand(UUID.randomUUID(),"CIN-1",100000,"VND","Booking",
        "https://cinema.example/result","https://cinema.example/api/payments/webhook/sepay",NOW.plusSeconds(600)); }
    private RawWebhookRequest ipn(String body,String key) { return new RawWebhookRequest("sepay",body.getBytes(StandardCharsets.UTF_8),Map.of("X-Secret-Key",key)); }
    private String payload(String amount) { return """
        {"timestamp":1234,"notification_type":"ORDER_PAID",
         "order":{"id":"order-uuid","order_id":"PAY1","order_invoice_number":"CIN-1","order_status":"CAPTURED","order_amount":"%s","order_currency":"VND"},
         "transaction":{"id":"tx1","transaction_type":"PAYMENT","transaction_status":"APPROVED","transaction_amount":"%s","transaction_currency":"VND","card_number":"4111XXXXXXXX1111"}}
        """.formatted(amount,amount); }
}
