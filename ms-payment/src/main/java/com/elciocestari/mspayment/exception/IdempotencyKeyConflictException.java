package com.elciocestari.mspayment.exception;

import java.util.UUID;

/**
 * The idempotency key was already used for a different payment (other cart, amount, currency, method or card).
 * The gateway is not called.
 */
public class IdempotencyKeyConflictException extends RuntimeException {
    public IdempotencyKeyConflictException(UUID idempotencyKey) {
        super("Idempotency-Key " + idempotencyKey + " was already used for a different payment");
    }
}
