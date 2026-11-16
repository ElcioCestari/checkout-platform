-- Idempotency of POST /payments: each attempt is identified by the Idempotency-Key sent by the BFF.
-- The row is created as PROCESSING before the gateway is called and completed afterwards, so a repeated request
-- with the same key never reaches the gateway again. Uniqueness is enforced by the database, not by a prior lookup.
ALTER TABLE payment ADD COLUMN idempotency_key UUID;
ALTER TABLE payment ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT now();

-- Attempts recorded before this migration had no key: give each one its own, so the column can be mandatory.
UPDATE payment SET idempotency_key = gen_random_uuid() WHERE idempotency_key IS NULL;
ALTER TABLE payment ALTER COLUMN idempotency_key SET NOT NULL;
ALTER TABLE payment ADD CONSTRAINT uk_payment_idempotency_key UNIQUE (idempotency_key);

-- PROCESSING: the attempt is registered and the gateway may be running; processed_at is set when it completes.
ALTER TABLE payment DROP CONSTRAINT payment_status_check;
ALTER TABLE payment ADD CONSTRAINT payment_status_check CHECK (status IN ('PROCESSING', 'APPROVED', 'DECLINED'));
ALTER TABLE payment ALTER COLUMN processed_at DROP NOT NULL;
ALTER TABLE payment ADD CONSTRAINT payment_processed_at_check CHECK (status = 'PROCESSING' OR processed_at IS NOT NULL);
