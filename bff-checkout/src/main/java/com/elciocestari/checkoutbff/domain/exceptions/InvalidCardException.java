package com.elciocestari.checkoutbff.domain.exceptions;

import java.util.UUID;

public class InvalidCardException extends RuntimeException {
    private final UUID cartId;

    public InvalidCardException(UUID cartId, String message) {
        super(message);
        this.cartId = cartId;
    }

    public UUID cartId() {
        return cartId;
    }
}
