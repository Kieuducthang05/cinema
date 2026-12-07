CREATE TABLE hold_created (
    booking_id uuid PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL
);

-- Booking can be removed independently, while the successful Hold still counts.
CREATE INDEX ix_hold_created_account_time ON hold_created (account_id, created_at DESC);
CREATE INDEX ix_hold_created_time ON hold_created (created_at);

INSERT INTO hold_created (booking_id, account_id, created_at)
SELECT id, customer_id, created_at FROM booking;
