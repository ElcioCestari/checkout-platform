package com.elciocestari.checkoutbff.application.result;

/** What a payment result reported by ms-payment did to the cart. */
public enum ReconciliationOutcome {
    /** The cart was waiting for this attempt (PROCESSING) and is now APPROVED. */
    APPROVED,
    /** The cart was already APPROVED by this attempt (the checkout response arrived first): nothing to do. */
    ALREADY_APPROVED,
    /** The attempt was declined and the cart was waiting for it: back to PENDING for another attempt. */
    RELEASED,
    /** A declined attempt the cart no longer holds (already released or replaced): nothing to do. */
    STALE,
    /**
     * Charged, but the cart does not hold this attempt. Should never happen; nothing is changed automatically and
     * it needs to be looked at (possible refund).
     */
    CHARGED_WITHOUT_ATTEMPT
}
