-- One row per payment attempt (approved or declined). Full card number and CVV are never stored:
-- only the last four digits (cards) or the simulated Pix code (Pix).
CREATE TABLE payment (
    payment_id       UUID          PRIMARY KEY,
    cart_id          UUID          NOT NULL,
    method_name      VARCHAR(100)  NOT NULL,
    method_type      VARCHAR(20)   NOT NULL CHECK (method_type IN ('CREDIT_CARD', 'DEBIT_CARD', 'PIX')),
    amount           NUMERIC(10,2) NOT NULL CHECK (amount > 0),
    currency         VARCHAR(3)    NOT NULL,
    status           VARCHAR(20)   NOT NULL CHECK (status IN ('APPROVED', 'DECLINED')),
    card_last_digits VARCHAR(4),
    pix_code         VARCHAR(20),
    processed_at     TIMESTAMPTZ   NOT NULL
);

-- cart_id is not unique: a cart may have a declined attempt followed by an approved one.
CREATE INDEX idx_payment_cart_id ON payment (cart_id);
