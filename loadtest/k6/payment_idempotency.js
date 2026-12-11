import { optionsFor, setupFixtures, run, teardown as cleanup, summarize } from './lib/payment-scenarios.js';
export const options = optionsFor('payment_idempotency');
export function setup() { return setupFixtures('payment_idempotency'); }
export default function(data) { run('payment_idempotency', data); }
export function teardown(data) { cleanup('payment_idempotency', data); }
export const handleSummary = summarize;
