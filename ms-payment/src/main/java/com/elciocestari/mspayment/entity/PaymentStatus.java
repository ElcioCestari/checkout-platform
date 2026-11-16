package com.elciocestari.mspayment.entity;

public enum PaymentStatus {
    /** Attempt registered under its idempotency key; the gateway may still be running. */
    PROCESSING,
    APPROVED,
    DECLINED;

    public boolean completed() {
        return this != PROCESSING;
    }
}
