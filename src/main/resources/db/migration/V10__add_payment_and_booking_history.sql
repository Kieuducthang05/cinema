-- B2: Preserve booking history (booking_item), separate active seat occupancy (booked_seat),
-- support EXPIRED/CANCELLED booking states and payment_source, and add payment/refund tables.

ALTER TABLE booking DROP CONSTRAINT ck_booking_status;
ALTER TABLE booking
    ADD CONSTRAINT ck_booking_status
        CHECK (status IN ('PENDING', 'CONFIRMED', 'EXPIRED', 'CANCELLED', 'REFUNDED')),
    ADD COLUMN payment_source varchar(20) NOT NULL DEFAULT 'GATEWAY'
        CONSTRAINT ck_booking_payment_source CHECK (payment_source IN ('GATEWAY', 'LEGACY_SIMULATED'));

-- Phase 1 confirmed/refunded bookings were simulated without real gateway transactions.
UPDATE booking
SET payment_source = 'LEGACY_SIMULATED'
WHERE status IN ('CONFIRMED', 'REFUNDED');

CREATE TABLE booking_item (
    booking_id  uuid   NOT NULL,
    showtime_id uuid   NOT NULL,
    seat_id     uuid   NOT NULL CONSTRAINT fk_booking_item_seat REFERENCES seat (id),
    price       bigint NOT NULL CHECK (price > 0),
    PRIMARY KEY (booking_id, seat_id),
    CONSTRAINT fk_booking_item_booking FOREIGN KEY (booking_id, showtime_id)
        REFERENCES booking (id, showtime_id) ON DELETE RESTRICT
);

INSERT INTO booking_item (booking_id, showtime_id, seat_id, price)
SELECT booking_id, showtime_id, seat_id, price
FROM booked_seat;

-- booked_seat represents active seat occupancy only; Phase 1 REFUNDED bookings no longer hold seats.
DELETE FROM booked_seat bs
USING booking b
WHERE bs.booking_id = b.id
  AND b.status = 'REFUNDED';

CREATE TABLE payment_attempt (
    id                      uuid         PRIMARY KEY,
    booking_id              uuid         NOT NULL CONSTRAINT fk_payment_attempt_booking REFERENCES booking (id),
    provider                varchar(30)  NOT NULL,
    merchant_reference      varchar(64)  NOT NULL CONSTRAINT uq_payment_attempt_merchant_ref UNIQUE,
    provider_reference      varchar(128),
    provider_transaction_id varchar(128),
    status                  varchar(20)  NOT NULL
        CONSTRAINT ck_payment_attempt_status
            CHECK (status IN ('CREATED', 'PENDING', 'UNKNOWN', 'SUCCEEDED', 'FAILED', 'EXPIRED')),
    amount                  bigint       NOT NULL CHECK (amount > 0),
    currency                varchar(3)   NOT NULL CHECK (currency = 'VND'),
    checkout_url            text,
    checkout_expires_at     timestamptz,
    provider_paid_at        timestamptz,
    last_error_code         varchar(64),
    last_error_message      text,
    created_at              timestamptz  NOT NULL,
    updated_at              timestamptz  NOT NULL
);

CREATE UNIQUE INDEX uq_payment_attempt_booking_active
    ON payment_attempt (booking_id)
    WHERE status IN ('CREATED', 'PENDING', 'UNKNOWN', 'SUCCEEDED');

CREATE UNIQUE INDEX uq_payment_attempt_provider_tx
    ON payment_attempt (provider, provider_transaction_id)
    WHERE provider_transaction_id IS NOT NULL;

CREATE INDEX idx_payment_attempt_reconcile
    ON payment_attempt (status, updated_at)
    WHERE status IN ('CREATED', 'PENDING', 'UNKNOWN');

CREATE TABLE payment_event (
    id                      uuid         PRIMARY KEY,
    provider                varchar(30)  NOT NULL,
    event_id                varchar(128) NOT NULL,
    payment_attempt_id      uuid         CONSTRAINT fk_payment_event_attempt REFERENCES payment_attempt (id),
    merchant_reference      varchar(64),
    provider_transaction_id varchar(128),
    normalized_status       varchar(20)  NOT NULL,
    processing_outcome      varchar(32)  NOT NULL
        CONSTRAINT ck_payment_event_outcome
            CHECK (processing_outcome IN ('APPLIED', 'IGNORED_DUPLICATE', 'IGNORED_STALE', 'MISMATCH_REVIEW', 'REJECTED')),
    sanitized_payload       text,
    received_at             timestamptz  NOT NULL,
    processed_at            timestamptz,
    CONSTRAINT uq_payment_event_provider_event UNIQUE (provider, event_id)
);

CREATE TABLE refund_request (
    id                 uuid         PRIMARY KEY,
    booking_id         uuid         NOT NULL CONSTRAINT fk_refund_request_booking REFERENCES booking (id),
    payment_attempt_id uuid         NOT NULL CONSTRAINT fk_refund_request_attempt REFERENCES payment_attempt (id)
                                            CONSTRAINT uq_refund_request_attempt UNIQUE,
    provider           varchar(30)  NOT NULL,
    idempotency_key    varchar(64)  NOT NULL,
    provider_refund_id varchar(128),
    amount             bigint       NOT NULL CHECK (amount > 0),
    currency           varchar(3)   NOT NULL CHECK (currency = 'VND'),
    reason             varchar(30)  NOT NULL
        CONSTRAINT ck_refund_request_reason
            CHECK (reason IN ('LATE_PAYMENT', 'SHOWTIME_CANCELLED', 'DUPLICATE_OVERPAYMENT')),
    status             varchar(20)  NOT NULL
        CONSTRAINT ck_refund_request_status
            CHECK (status IN ('REQUESTED', 'PROCESSING', 'SUCCEEDED', 'FAILED')),
    attempt_count      integer      NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at    timestamptz  NOT NULL,
    lease_token        uuid,
    lease_expires_at   timestamptz,
    last_error         text,
    created_at         timestamptz  NOT NULL,
    updated_at         timestamptz  NOT NULL,
    CONSTRAINT uq_refund_request_provider_idempotency UNIQUE (provider, idempotency_key)
);

CREATE INDEX idx_refund_request_claimable
    ON refund_request (status, next_attempt_at, lease_expires_at)
    WHERE status IN ('REQUESTED', 'PROCESSING');
