ALTER TABLE account ADD COLUMN email_verified_at timestamptz;

CREATE TABLE email_verification_token (
    account_id uuid PRIMARY KEY REFERENCES account (id) ON DELETE CASCADE,
    token_hash bytea NOT NULL UNIQUE CHECK (octet_length(token_hash) = 32),
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz
);

CREATE TABLE email_verification_outbox (
    account_id uuid PRIMARY KEY REFERENCES email_verification_token (account_id) ON DELETE CASCADE,
    delivery_id uuid NOT NULL UNIQUE,
    encrypted_token bytea NOT NULL,
    expires_at timestamptz NOT NULL,
    next_attempt_at timestamptz NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    lease_id uuid,
    lease_until timestamptz
);

CREATE INDEX ix_verification_outbox_due ON email_verification_outbox (next_attempt_at);
CREATE INDEX ix_verification_outbox_expiry ON email_verification_outbox (expires_at);
