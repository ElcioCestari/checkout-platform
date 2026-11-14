package com.elciocestari.checkoutbff.domain.exceptions;

import java.util.UUID;

public class PaymentMethodNotAvailableException extends RuntimeException {
    private final UUID cartId;

    public PaymentMethodNotAvailableException(UUID cartId) {
        super("Payment method is not available for this cart");
        this.cartId = cartId;
    }

    public UUID cartId() {
        return cartId;
    }
}
