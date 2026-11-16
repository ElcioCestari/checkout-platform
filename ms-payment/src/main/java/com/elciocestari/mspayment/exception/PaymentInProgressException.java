package com.elciocestari.mspayment.exception;

import java.util.UUID;

/**
 * An attempt with this idempotency key is registered but has no result yet (another request is running the
 * gateway). The gateway is not called again; the caller may repeat the same request later to get the result.
 */
public class PaymentInProgressException extends RuntimeException {
    public PaymentInProgressException(UUID idempotencyKey) {
        super("Payment with Idempotency-Key " + idempotencyKey + " is still being processed");
    }
}
