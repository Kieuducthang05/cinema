-- V13 sent checkout requests while the durable status was still CREATED.
-- Query these references before deciding whether a provider permits a replay.
UPDATE payment_attempt SET status = 'UNKNOWN' WHERE status = 'CREATED';
