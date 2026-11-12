package com.elciocestari.checkoutbff.domain.exceptions;

import java.util.UUID;

public class CartNotFoundException extends RuntimeException {
    private final UUID cartId;

    public CartNotFoundException(UUID cartId) {
        super("Cart not found: " + cartId);
        this.cartId = cartId;
    }

    public UUID cartId() {
        return cartId;
    }
}
