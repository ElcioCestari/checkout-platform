package com.elciocestari.checkoutbff.domain.exceptions;

public class InvalidCheckoutException extends RuntimeException {
    public InvalidCheckoutException(String message) {
        super(message);
    }
}
