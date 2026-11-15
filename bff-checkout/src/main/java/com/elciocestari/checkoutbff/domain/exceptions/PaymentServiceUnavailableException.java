package com.elciocestari.checkoutbff.domain.exceptions;

import java.util.UUID;

/**
 * The payment service could not be reached or refused the request, so the payment was certainly not processed
 * (connection refused, circuit open, 4xx). The cart can be released for a new attempt.
 */
public class PaymentServiceUnavailableException extends RuntimeException {
    private final UUID cartId;

    public PaymentServiceUnavailableException(UUID cartId, Throwable cause) {
        super("Payment service unavailable", cause);
        this.cartId = cartId;
    }

    public UUID cartId() {
        return cartId;
    }
}
