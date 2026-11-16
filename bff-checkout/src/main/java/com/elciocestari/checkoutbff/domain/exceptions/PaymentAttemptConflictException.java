package com.elciocestari.checkoutbff.domain.exceptions;

import java.util.UUID;

/**
 * The payment service refused the attempt's idempotency key without charging: the attempt is still being processed
 * by another request, or the key was used with different payment data (e.g. the user repeated the checkout with
 * another card). The original attempt may have been charged, so the cart must stay PROCESSING.
 * <p>
 * Shown to the frontend as a {@link DuplicatePaymentException} ("já está sendo processado").
 */
public class PaymentAttemptConflictException extends DuplicatePaymentException {
    public enum Reason { IN_PROGRESS, DIFFERENT_PAYMENT_DATA }

    private final Reason reason;

    public PaymentAttemptConflictException(UUID cartId, Reason reason, Throwable cause) {
        super(cartId, "Payment attempt conflict: " + reason, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
