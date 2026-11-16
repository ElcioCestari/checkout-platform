package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.messaging;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Event published by ms-payment ({@code PaymentApproved} / {@code PaymentDeclined}). Only {@code cartId},
 * {@code idempotencyKey} and {@code status} are used; the other fields go to the logs.
 */
record PaymentResultMessage(
        UUID eventId,
        String eventType,
        UUID paymentId,
        UUID cartId,
        UUID idempotencyKey,
        String status,
        BigDecimal amount,
        String currency,
        Instant processedAt
) {
}
