package vn.edu.uet.cinema.persistence.payment.gateway.sepay;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import vn.edu.uet.cinema.business.payment.*;
import vn.edu.uet.cinema.persistence.payment.gateway.AbstractPaymentGatewayAdapter;

/** SePay Payment Gateway contract checked against developer.sepay.vn on 2026-12-11.
 * Checkout is form POST -> 302; REST uses a separate host/Basic Auth; IPN has a separate secret.
 * This product has no documented general full-refund endpoint. Never mix its IDs with SePay VA API IDs.
 */
public class SePayPaymentAdapter extends AbstractPaymentGatewayAdapter {
    public static final String PROVIDER_CODE = "sepay";
    public static final String SIGNATURE_HEADER = "X-Secret-Key";
    private final Clock clock;
    private final String merchant, secret, ipnSecret;
    private final RestClient checkout, api;
    private final URI checkoutOrigin;

    public SePayPaymentAdapter(Clock clock, String merchant, String secret, String ipnSecret,
        RestClient checkout, RestClient api, ObjectMapper mapper, String checkoutBaseUrl) {
        super(mapper);
        this.clock=clock; this.merchant=merchant; this.secret=secret; this.ipnSecret=ipnSecret;
        this.checkout=checkout; this.api=api; this.checkoutOrigin=URI.create(checkoutBaseUrl);
        if (merchant==null || merchant.isBlank() || secret==null || secret.isBlank()
            || ipnSecret==null || ipnSecret.isBlank()) throw new IllegalArgumentException("SePay merchant, API and IPN keys are required");
    }
    @Override public String providerCode() { return PROVIDER_CODE; }

    @Override public CheckoutSession createCheckout(CreateCheckoutCommand command) {
        var fields=new LinkedHashMap<String,String>();
        fields.put("order_amount",Long.toString(command.amount()));
        fields.put("merchant",merchant); fields.put("currency",command.currency()); fields.put("operation","PURCHASE");
        fields.put("order_description",command.description()); fields.put("order_invoice_number",command.merchantReference());
        fields.put("success_url",command.returnUrl()); fields.put("error_url",command.returnUrl()); fields.put("cancel_url",command.returnUrl());
        fields.put("signature",signForm(fields,secret));
        var form=new LinkedMultiValueMap<String,String>(); fields.forEach(form::add);
        try {
            return checkout.post().uri("/v1/checkout/init").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form).exchange((request,response)->{
                    int code=response.getStatusCode().value();
                    if(code!=302 && code!=303) throw httpError(code);
                    URI location=response.getHeaders().getLocation();
                    if(location==null) throw invalid("SePay checkout did not return a Location");
                    URI resolved=checkoutOrigin.resolve(location);
                    if(!java.util.Objects.equals(resolved.getScheme(),checkoutOrigin.getScheme())
                        || !java.util.Objects.equals(resolved.getRawAuthority(),checkoutOrigin.getRawAuthority())
                        || !"/v1/checkout".equals(resolved.getPath())) throw invalid("Unexpected SePay checkout redirect");
                    String providerRef=UriComponentsBuilder.fromUri(resolved).build().getQueryParams().getFirst("order_id");
                    return new CheckoutSession(PROVIDER_CODE,command.merchantReference(),providerRef,resolved.toString(),command.expiresAt());
                });
        } catch(ResourceAccessException e) { throw timeout("SEPAY_CHECKOUT_TIMEOUT"); }
    }

    public static String signForm(Map<String,String> fields,String key) {
        String[] order={"order_amount","merchant","currency","operation","order_description","order_invoice_number",
            "customer_id","payment_method","success_url","error_url","cancel_url"};
        var signed=new java.util.ArrayList<String>();
        for(String name:order) { String value=fields.get(name); if(value!=null && !value.isEmpty() && !value.equals("0")) signed.add(name+"="+value); }
        try {
            Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(String.join(",",signed).getBytes(StandardCharsets.UTF_8)));
        } catch(java.security.GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    @Override public ProviderPaymentStatus queryPayment(String reference,String providerReference) {
        try {
            String raw=api.get().uri("/v1/order/detail/{invoice}",reference).retrieve().body(String.class);
            JsonNode order=readJson(raw.getBytes(StandardCharsets.UTF_8),"SEPAY_INVALID_RESPONSE").get("data");
            if(order==null || !reference.equals(requiredText(order,"order_invoice_number","SEPAY_INVOICE_MISMATCH"))) throw invalid("SePay invoice mismatch");
            PaymentStatus status=mapStatus(requiredText(order,"order_status","SEPAY_MISSING_STATUS"));
            String txId=null;
            JsonNode transactions=order.get("transactions");
            if(transactions!=null && transactions.isArray()) for(JsonNode tx:transactions) {
                if("PAYMENT".equals(nullableText(tx,"transaction_type")) && "APPROVED".equals(nullableText(tx,"transaction_status"))) {
                    if(txId!=null) throw invalid("Multiple approved payments require manual reconciliation");
                    txId=requiredText(tx,"id","SEPAY_MISSING_TRANSACTION_ID");
                    if(amount(tx,"transaction_amount")!=amount(order,"order_amount")
                        || !requiredText(tx,"transaction_currency","SEPAY_MISSING_CURRENCY").equals(requiredText(order,"order_currency","SEPAY_MISSING_CURRENCY")))
                        throw invalid("SePay transaction amount or currency mismatch");
                }
            }
            if(status==PaymentStatus.SUCCEEDED && txId==null) status=PaymentStatus.UNKNOWN;
            return new ProviderPaymentStatus(PROVIDER_CODE,reference,nullableText(order,"order_id"),txId,status,
                amount(order,"order_amount"),requiredText(order,"order_currency","SEPAY_MISSING_CURRENCY"),null,"SEPAY_QUERY","SePay order queried");
        } catch(ResourceAccessException e) { throw timeout("SEPAY_QUERY_TIMEOUT"); }
        catch(RestClientResponseException e) {
            if(e.getStatusCode().value()==404) return new ProviderPaymentStatus(PROVIDER_CODE,reference,providerReference,null,
                PaymentStatus.UNKNOWN,0,"VND",null,"SEPAY_NOT_FOUND","Order not visible yet; do not create another charge");
            throw httpError(e.getStatusCode().value());
        }
    }

    @Override public VerifiedPaymentNotification verifyAndParseWebhook(RawWebhookRequest request) {
        String supplied=request.header(SIGNATURE_HEADER);
        if(supplied==null || !MessageDigest.isEqual(ipnSecret.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))
            throw new InvalidWebhookSignatureException("Invalid SePay IPN key");
        JsonNode root=readJson(request.rawBody(),"SEPAY_INVALID_JSON");
        String type=requiredText(root,"notification_type","SEPAY_MISSING_TYPE");
        JsonNode order=root.get("order"), tx=root.get("transaction");
        if(order==null || tx==null) throw invalid("Missing SePay order or transaction");
        String ref=requiredText(order,"order_invoice_number","SEPAY_MISSING_INVOICE");
        String orderId=requiredText(order,"order_id","SEPAY_MISSING_ORDER_ID");
        String txId=requiredText(tx,"id","SEPAY_MISSING_TRANSACTION_ID");
        String event=type+":"+requiredText(order,"id","SEPAY_MISSING_ORDER_UUID")+":"+txId;
        if(event.length()>128) throw invalid("SePay event identifier is too long");
        PaymentStatus status=PaymentStatus.UNKNOWN;
        if("ORDER_PAID".equals(type)) {
            if(!"CAPTURED".equals(nullableText(order,"order_status")) || !"PAYMENT".equals(nullableText(tx,"transaction_type"))
                || !"APPROVED".equals(nullableText(tx,"transaction_status"))) throw invalid("Inconsistent SePay paid notification");
            status=PaymentStatus.SUCCEEDED;
        } else if(!"TRANSACTION_VOID".equals(type)) throw invalid("Unsupported SePay notification type");
        long paid=amount(tx,"transaction_amount"); String currency=requiredText(tx,"transaction_currency","SEPAY_MISSING_CURRENCY");
        if(paid!=amount(order,"order_amount") || !currency.equals(requiredText(order,"order_currency","SEPAY_MISSING_CURRENCY")))
            throw invalid("SePay order and transaction disagree");
        Instant at=clock.instant();
        return new VerifiedPaymentNotification(PROVIDER_CODE,event,ref,orderId,txId,status,paid,currency,at,
            sanitizePayload(event,ref,txId,status,paid,currency,at));
    }

    @Override public RefundGatewayResult requestRefund(RefundCommand command) { return unsupportedRefund(); }
    @Override public RefundGatewayResult queryRefund(String key,String providerRefundId,String transactionId) { return unsupportedRefund(); }
    private RefundGatewayResult unsupportedRefund() {
        return new RefundGatewayResult(RefundStatus.FAILED,null,false,"SEPAY_PG_REFUND_REQUIRES_MANUAL_REVIEW",
            "No verified general refund contract for this Payment Gateway merchant; manual reconciliation required");
    }
    private static long amount(JsonNode root,String field) {
        try { long result=new BigDecimal(root.get(field).isNumber() ? root.get(field).toString() : root.get(field).asString()).longValueExact(); if(result<=0) throw invalid("Non-positive SePay amount"); return result; }
        catch(RuntimeException e) { throw invalid("Invalid integer VND amount in SePay response"); }
    }
    private static PaymentStatus mapStatus(String state) {
        return switch(state) { case "CAPTURED" -> PaymentStatus.SUCCEEDED; case "CANCELLED" -> PaymentStatus.FAILED;
            case "AUTHENTICATION_NOT_NEEDED","PENDING" -> PaymentStatus.PENDING; default -> PaymentStatus.UNKNOWN; };
    }
    private static PaymentGatewayException invalid(String message) { return new PaymentGatewayException(PaymentGatewayErrorType.INVALID_PAYLOAD,"SEPAY_INVALID_RESPONSE",message); }
    private static PaymentGatewayException timeout(String code) { return new PaymentGatewayException(PaymentGatewayErrorType.TIMEOUT_UNKNOWN,code,"SePay response unknown; reconcile the existing reference"); }
    private static PaymentGatewayException httpError(int code) {
        return new PaymentGatewayException(code==429 || code>=500 ? PaymentGatewayErrorType.RETRYABLE_FAILURE : PaymentGatewayErrorType.TERMINAL_FAILURE,
            "SEPAY_HTTP_"+code,"SePay returned HTTP "+code);
    }
}
