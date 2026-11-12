package com.elciocestari.checkoutbff.domain.exceptions;

import java.util.UUID;

public class PaymentDeclinedException extends RuntimeException {
    private final UUID cartId;

    public PaymentDeclinedException(UUID cartId) {
        super("Payment was declined");
        this.cartId = cartId;
    }

    public UUID cartId() {
        return cartId;
    }
}
