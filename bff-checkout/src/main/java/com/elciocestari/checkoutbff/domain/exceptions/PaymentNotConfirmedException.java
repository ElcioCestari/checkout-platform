package com.elciocestari.checkoutbff.domain.exceptions;

import java.util.UUID;

/**
 * The request reached the payment service but no valid answer came back (timeout, 5xx, empty body): the payment
 * may have been processed. The cart must not be released, otherwise a new attempt could charge twice.
 */
public class PaymentNotConfirmedException extends RuntimeException {
    private final UUID cartId;

    public PaymentNotConfirmedException(UUID cartId, Throwable cause) {
        super("Payment outcome could not be confirmed", cause);
        this.cartId = cartId;
    }

    public UUID cartId() {
        return cartId;
    }
}
