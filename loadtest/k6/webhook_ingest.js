import { optionsFor, setupFixtures, run, teardown as cleanup, summarize } from './lib/payment-scenarios.js';
export const options = optionsFor('webhook_ingest');
export function setup() { return setupFixtures('webhook_ingest'); }
export default function(data) { run('webhook_ingest', data); }
export function teardown(data) { cleanup('webhook_ingest', data); }
export const handleSummary = summarize;
