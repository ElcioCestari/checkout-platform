package com.elciocestari.checkoutbff.domain.exceptions;

/**
 * The payment methods source could not be queried (timeout, connection failure, unexpected response).
 */
public class PaymentMethodsUnavailableException extends RuntimeException {
    public PaymentMethodsUnavailableException(Throwable cause) {
        super("Payment methods unavailable", cause);
    }
}
