package com.elciocestari.mspayment.exception;

/**
 * The payment request breaks the contract (missing field, invalid amount, card data for Pix, ...).
 */
public class InvalidPaymentRequestException extends RuntimeException {
    public InvalidPaymentRequestException(String message) {
        super(message);
    }
}
