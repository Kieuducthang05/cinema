import { optionsFor, setupFixtures, run, teardown as cleanup, summarize } from './lib/payment-scenarios.js';
export const options = optionsFor('payment_poll');
export function setup() { return setupFixtures('payment_poll'); }
export default function(data) { run('payment_poll', data); }
export function teardown(data) { cleanup('payment_poll', data); }
export const handleSummary = summarize;
