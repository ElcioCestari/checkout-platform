package com.elciocestari.checkoutbff.application.command;

import java.util.UUID;

/**
 * Result of a payment attempt reported by ms-payment, independently of the checkout request that started it.
 *
 * @param attemptKey idempotency key of the attempt (the one persisted in the cart and sent to ms-payment)
 * @param approved   {@code true} if charged, {@code false} if declined
 */
public record PaymentResultCommand(UUID cartId, UUID attemptKey, boolean approved) {
}
