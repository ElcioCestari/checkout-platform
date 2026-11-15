-- Carts created by the pre-checkout. Card data (full number, CVV) is never stored.
CREATE TABLE cart (
    cart_id    UUID        PRIMARY KEY,
    status     VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'PROCESSING', 'APPROVED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Snapshot of the products at pre-checkout time (no foreign key to ms-produtos, which has its own database).
-- The key is the position, not the slug: the same product may appear more than once in a cart.
CREATE TABLE cart_product (
    cart_id     UUID          NOT NULL REFERENCES cart (cart_id) ON DELETE CASCADE,
    position    INT           NOT NULL,
    slug        VARCHAR(100)  NOT NULL,
    name        VARCHAR(200)  NOT NULL,
    description VARCHAR(500),
    price       NUMERIC(10,2) NOT NULL,
    currency    VARCHAR(3)    NOT NULL,
    PRIMARY KEY (cart_id, position)
);

-- Payment methods offered for the cart at pre-checkout time, in display order.
CREATE TABLE cart_payment_method (
    cart_id  UUID         NOT NULL REFERENCES cart (cart_id) ON DELETE CASCADE,
    position INT          NOT NULL,
    name     VARCHAR(100) NOT NULL,
    type     VARCHAR(20)  NOT NULL CHECK (type IN ('CREDIT_CARD', 'DEBIT_CARD', 'PIX')),
    PRIMARY KEY (cart_id, position)
);
