import http from 'k6/http';
import crypto from 'k6/crypto';
import { check, fail } from 'k6';

export function paymentCheckout(baseUrl, bookingId, headers, params = {}) {
    const response = http.post(`${baseUrl}/api/bookings/${bookingId}/payment`, '', { ...params, headers });
    const valid = check(response, { 'checkout returns its booking and a usable attempt': (r) => {
        if (![200, 201].includes(r.status)) return false;
        const p = r.json();
        return p.bookingId === bookingId && typeof p.attemptId === 'string'
            && typeof p.merchantReference === 'string' && p.amount > 0 && p.currency === 'VND'
            && ['PENDING', 'SUCCEEDED'].includes(p.paymentStatus);
    }});
    if (!valid) fail(`checkout failed: HTTP ${response.status}`);
    return response.json();
}

export function fakeWebhook(baseUrl, payment, eventId, status = 'SUCCEEDED', params = {}, badSignature = false) {
    const secret = __ENV.FAKE_PAYMENT_WEBHOOK_SECRET;
    if (!secret) fail('FAKE_PAYMENT_WEBHOOK_SECRET is required for the fake-only load test');
    const payload = JSON.stringify({ eventId, merchantReference: payment.merchantReference,
        providerTransactionId: `load-${payment.attemptId}`, status, amount: payment.amount, currency: payment.currency });
    return http.post(`${baseUrl}/api/payments/webhook/fake`, payload, { ...params,
        headers: { 'Content-Type': 'application/json', 'X-Fake-Signature': badSignature ? 'invalid' : crypto.hmac('sha256', secret, payload, 'hex') } });
}

export function confirmFakePayment(baseUrl, bookingId, payment, headers, params = {}) {
    if (payment.provider !== 'fake') fail('This load test only sends simulated payments to the fake provider');
    const webhook = fakeWebhook(baseUrl, payment, `paid-${payment.attemptId}`, 'SUCCEEDED', params);
    if (!check(webhook, { 'signed payment webhook acknowledged': r => r.status === 200 })) fail('webhook failed');
    const response = http.get(`${baseUrl}/api/bookings/${bookingId}/payment`, { ...params, headers });
    if (!check(response, { 'payment confirms the held Booking': r => r.status === 200
        && r.json('bookingId') === bookingId && r.json('bookingStatus') === 'CONFIRMED'
        && r.json('paymentStatus') === 'SUCCEEDED' })) fail('payment was not confirmed');
    return response.json();
}
