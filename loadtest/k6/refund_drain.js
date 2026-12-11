import { optionsFor, setupFixtures, run, teardown as cleanup, summarize } from './lib/payment-scenarios.js';
export const options = optionsFor('refund_drain');
export function setup() { return setupFixtures('refund_drain'); }
export default function(data) { run('refund_drain', data); }
export function teardown(data) { cleanup('refund_drain', data); }
export const handleSummary = summarize;
