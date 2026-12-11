import http from 'k6/http';
import exec from 'k6/execution';
import { check, fail, sleep } from 'k6';
import { Trend } from 'k6/metrics';
import { paymentCheckout, confirmFakePayment, fakeWebhook } from './payments.js';
const fixture = JSON.parse(open(__ENV.PAYMENT_FIXTURE || '../../b/fixture.json'));
const base = __ENV.BASE_URL || fixture.baseUrl || 'http://localhost:8080';
const convergence = new Trend('refund_convergence_ms');
const observedRefunds = new Set();
const load = { tags: { phase: 'load' } };
export function optionsFor(mode) {
    const vus = Number(__ENV.VUS || 5);
    return { vus, duration: __ENV.DURATION || '15s', summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
        thresholds: { checks: ['rate==1'], http_req_failed: ['rate==0'], http_req_duration: ['p(95)<2000'],
            ...(mode === 'refund_drain' ? { refund_convergence_ms: ['p(95)<10000'] } : {}) } };
}
function auth(token) { return { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` }; }
function requireStatus(res, status, message) { if (!check(res, { [message]: r => r.status === status })) fail(message + ': HTTP ' + res.status); }
export function setupFixtures(mode) {
    if (!fixture.customers?.length) fail('missing disposable payment fixture');
    if (!__ENV.FAKE_PAYMENT_WEBHOOK_SECRET) fail('fake webhook key is required');
    const rows = fixture.customers.map((c, i) => {
        const headers = auth(c.token);
        const hold = http.post(`${base}/api/bookings`, JSON.stringify({ showtimeId: c.showtimeId, seatIds: c.seatIds }), { headers });
        requireStatus(hold, 201, 'fixture hold created');
        const bookingId = hold.json('id');
        const row = { ...c, bookingId, headers };
        if (mode !== 'payment_idempotency') row.payment = paymentCheckout(base, bookingId, headers);
        if (mode === 'refund_drain' || mode === 'payment_poll') confirmFakePayment(base, bookingId, row.payment, headers);
        return row;
    });
    if (mode === 'refund_drain') {
        const started = Date.now();
        for (const id of [...new Set(rows.map(r => r.showtimeId))]) {
            const res = http.post(`${base}/api/showtimes/${id}/cancellation`, JSON.stringify({ reason: 'EQUIPMENT_FAILURE', note: 'Disposable B load test' }), { headers: auth(fixture.adminToken) });
            requireStatus(res, 200, 'showtime cancellation accepted');
        }
        return { rows, started };
    }
    return { rows };
}
export function run(mode, data) {
    const row = data.rows[(exec.vu.idInTest - 1) % data.rows.length];
    if (mode === 'payment_poll') {
        const res = http.get(`${base}/api/bookings/${row.bookingId}/payment`, { ...load, headers: row.headers });
        if (!check(res, { 'poll is authoritative': r => r.status === 200 && r.json('paymentStatus') === 'SUCCEEDED' && r.json('bookingStatus') === 'CONFIRMED' })) fail('poll mismatch');
    } else if (mode === 'payment_idempotency') {
        const batch = http.batch(Array.from({ length: 8 }, () => ['POST', `${base}/api/bookings/${row.bookingId}/payment`, '', { ...load, headers: row.headers }]));
        const ids = new Set(batch.filter(r => [200, 201].includes(r.status)).map(r => r.json('attemptId')));
        if (!check(batch, { 'retries reuse exactly one attempt': rs => ids.size === 1 && rs.every(r => [200, 201].includes(r.status)) })) fail('duplicate checkout');
    } else if (mode === 'webhook_ingest') {
        const paid = fakeWebhook(base, row.payment, `paid-${row.payment.attemptId}`, 'SUCCEEDED', load);
        requireStatus(paid, 200, 'paid webhook accepted');
        requireStatus(fakeWebhook(base, row.payment, `paid-${row.payment.attemptId}`, 'SUCCEEDED', load), 200, 'duplicate acknowledged');
        requireStatus(fakeWebhook(base, row.payment, `stale-${row.payment.attemptId}`, 'FAILED', load), 200, 'stale acknowledged');
        requireStatus(fakeWebhook(base, row.payment, `bad-${row.payment.attemptId}`, 'SUCCEEDED', { ...load, responseCallback: http.expectedStatuses(401) }, true), 401, 'forged webhook rejected');
        const res = http.get(`${base}/api/bookings/${row.bookingId}/payment`, { ...load, headers: row.headers });
        if (!check(res, { 'stale event never reverses success': r => r.status === 200 && r.json('paymentStatus') === 'SUCCEEDED' })) fail('state regressed');
    } else if (mode === 'refund_drain') {
        const res = http.get(`${base}/api/bookings/${row.bookingId}/payment`, { ...load, headers: row.headers });
        requireStatus(res, 200, 'refund status readable');
        const state = res.json('refund.status');
        if (state === 'SUCCEEDED' && !observedRefunds.has(row.bookingId)) {
            convergence.add(Date.now() - data.started); observedRefunds.add(row.bookingId);
        }
        else if (state === 'FAILED') fail('refund failed');
        sleep(0.1);
    }
}
export function teardown(mode, data) {
    for (const row of data.rows) {
        const res = http.get(`${base}/api/bookings/${row.bookingId}/payment`, { headers: row.headers });
        requireStatus(res, 200, 'final payment readable');
        if (mode === 'refund_drain' && !check(res, { 'all refunds converge': r => r.json('refund.status') === 'SUCCEEDED' })) fail('refund queue not drained');
    }
}
export function summarize(data) {
    delete data.setup_data;
    return { stdout: JSON.stringify({ checks: data.metrics.checks?.values, duration: data.metrics.http_req_duration?.values }),
        [__ENV.SUMMARY_FILE || 'summary-payment.json']: JSON.stringify(data, null, 2) };
}
