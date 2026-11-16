-- Transactional outbox: the event that announces a payment result is written in the same transaction that records
-- the result, so either both exist or neither does. A separate publisher sends pending rows to RabbitMQ and sets
-- published_at once the broker confirms. Never contains card data.
CREATE TABLE payment_outbox (
    event_id     UUID         PRIMARY KEY,
    payment_id   UUID         NOT NULL REFERENCES payment (payment_id),
    event_type   VARCHAR(40)  NOT NULL,
    routing_key  VARCHAR(100) NOT NULL,
    payload      JSONB        NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    -- one result per attempt, so at most one event per payment
    CONSTRAINT uk_payment_outbox_payment_id UNIQUE (payment_id)
);

-- The publisher only reads pending rows, oldest first.
CREATE INDEX idx_payment_outbox_pending ON payment_outbox (created_at) WHERE published_at IS NULL;
