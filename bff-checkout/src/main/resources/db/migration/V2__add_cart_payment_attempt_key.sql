-- Idempotency key of the cart's current payment attempt, sent to ms-payment as the Idempotency-Key header.
-- Set together with PENDING -> PROCESSING (one atomic UPDATE) before ms-payment is called, so it survives a BFF
-- restart and a repeated checkout of the same attempt reuses it. Cleared when the cart goes back to PENDING
-- (declined / certainly not processed), so the next legitimate attempt gets a new key. Kept once APPROVED.
-- Carts already PROCESSING before this migration have no key: they cannot be repeated and keep today's behaviour.
ALTER TABLE cart ADD COLUMN payment_attempt_key UUID;
ALTER TABLE cart ADD CONSTRAINT uk_cart_payment_attempt_key UNIQUE (payment_attempt_key);
