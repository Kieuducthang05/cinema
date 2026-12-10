-- V10/V11 were already published on phase2-c. Keep their checksums and data.
-- Convert the SHA-256 representation without invalidating outstanding tokens.
ALTER TABLE email_verification_token
    DROP CONSTRAINT email_verification_token_token_hash_check;
ALTER TABLE email_verification_token
    ALTER COLUMN token_hash TYPE varchar(64) USING encode(token_hash, 'hex');
ALTER TABLE email_verification_token RENAME COLUMN consumed_at TO used_at;
ALTER TABLE email_verification_token
    ADD CONSTRAINT ck_verification_hash_hex CHECK (token_hash ~ '^[0-9a-f]{64}$');

CREATE TABLE api_rate_bucket (
    bucket_key varchar(64) PRIMARY KEY,
    events text NOT NULL,
    expires_at timestamptz NOT NULL
);
CREATE INDEX ix_api_rate_bucket_expiry ON api_rate_bucket(expires_at);

CREATE TABLE verification_outbox (
    id uuid PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES account(id) ON DELETE CASCADE,
    payload text NOT NULL,
    expires_at timestamptz NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL,
    lease_until timestamptz
);

-- The existing delivery ID is AES-GCM associated data. Keep it, the ciphertext,
-- expiry, attempts, backoff and outstanding lease. The worker can read both formats.
INSERT INTO verification_outbox(id, account_id, payload, expires_at, attempts, next_attempt_at, lease_until)
SELECT delivery_id, account_id,
       'legacy:v1:' || translate(encode(encrypted_token, 'base64'), E'\n\r', ''),
       expires_at, attempts, next_attempt_at, lease_until
FROM email_verification_outbox;

DROP TABLE email_verification_outbox;
CREATE INDEX ix_verification_outbox_due ON verification_outbox(next_attempt_at);

-- hold_created, its booking-independent history, and account verification times
-- stay intact, including the V10 backfill of bookings created before security rollout.
