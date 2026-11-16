package com.elciocestari.checkoutbff.domain.models;

import java.util.List;
import java.util.UUID;

/**
 * @param paymentAttemptKey idempotency key of the current (or approved) payment attempt; {@code null} while the
 *                          cart is {@code PENDING}. Sent to ms-payment as {@code Idempotency-Key}.
 */
public record Cart(
        UUID cartId,
        List<Product> products,
        List<PaymentMethod> paymentMethods,
        CartStatus status,
        UUID paymentAttemptKey
) {
    public Cart {
        products = List.copyOf(products);
        paymentMethods = List.copyOf(paymentMethods);
    }

    /** A cart without a payment attempt. */
    public Cart(UUID cartId, List<Product> products, List<PaymentMethod> paymentMethods, CartStatus status) {
        this(cartId, products, paymentMethods, status, null);
    }

    public Cart withStatus(CartStatus newStatus) {
        return new Cart(cartId, products, paymentMethods, newStatus, paymentAttemptKey);
    }

    public Cart withPaymentAttempt(CartStatus newStatus, UUID attemptKey) {
        return new Cart(cartId, products, paymentMethods, newStatus, attemptKey);
    }

    /**
     * A previous checkout left the cart {@code PROCESSING} with a persisted key (outcome unknown, or approval not
     * recorded): a new checkout repeats that same attempt instead of starting another one.
     */
    public boolean hasAttemptInProgress() {
        return status == CartStatus.PROCESSING && paymentAttemptKey != null;
    }
}
