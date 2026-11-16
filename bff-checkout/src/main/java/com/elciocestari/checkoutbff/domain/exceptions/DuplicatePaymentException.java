package com.elciocestari.checkoutbff.domain.exceptions;

import java.util.UUID;

public class DuplicatePaymentException extends RuntimeException {
    private final UUID cartId;

    public DuplicatePaymentException(UUID cartId) {
        super("Cart payment is already processing or has been approved");
        this.cartId = cartId;
    }

    protected DuplicatePaymentException(UUID cartId, String message, Throwable cause) {
        super(message, cause);
        this.cartId = cartId;
    }

    public UUID cartId() {
        return cartId;
    }
}
