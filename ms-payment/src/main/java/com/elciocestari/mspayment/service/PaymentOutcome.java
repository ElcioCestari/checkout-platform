package com.elciocestari.mspayment.service;

import com.elciocestari.mspayment.entity.Payment;

/**
 * @param replayed {@code true} when the result was already recorded under the same idempotency key and is returned
 *                 as it was, without calling the gateway
 */
public record PaymentOutcome(Payment payment, boolean replayed) {
}
