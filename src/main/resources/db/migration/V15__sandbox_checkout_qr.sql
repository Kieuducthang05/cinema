-- Keep the provider PNG out of status queries, caches and webhook logs.
ALTER TABLE payment_attempt
    ADD COLUMN checkout_qr bytea,
    ADD COLUMN checkout_va varchar(50);
