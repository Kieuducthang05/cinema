-- Only statements that change the number of keys touch this row. A rollback
-- reverses both the admission and its count. Preserve already active windows.
CREATE TABLE api_rate_capacity (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    used bigint NOT NULL CHECK (used >= 0)
);
INSERT INTO api_rate_capacity (used) SELECT count(*) FROM api_rate_bucket;

CREATE FUNCTION track_rate_capacity() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    delta bigint;
BEGIN
    IF TG_OP = 'TRUNCATE' THEN
        UPDATE api_rate_capacity SET used = 0;
        RETURN NULL;
    END IF;
    SELECT count(*) INTO delta FROM changed;
    IF delta > 0 THEN
        UPDATE api_rate_capacity
        SET used = used + CASE WHEN TG_OP = 'INSERT' THEN delta ELSE -delta END;
    END IF;
    RETURN NULL;
END;
$$;

CREATE TRIGGER rate_capacity_insert AFTER INSERT ON api_rate_bucket
REFERENCING NEW TABLE AS changed FOR EACH STATEMENT EXECUTE FUNCTION track_rate_capacity();
CREATE TRIGGER rate_capacity_delete AFTER DELETE ON api_rate_bucket
REFERENCING OLD TABLE AS changed FOR EACH STATEMENT EXECUTE FUNCTION track_rate_capacity();
CREATE TRIGGER rate_capacity_reset AFTER TRUNCATE ON api_rate_bucket
FOR EACH STATEMENT EXECUTE FUNCTION track_rate_capacity();
