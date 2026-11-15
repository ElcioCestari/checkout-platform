package com.elciocestari.mspayment.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Result of one payment attempt, approved or declined. Never contains the full card number or the CVV:
 * only the last four digits (card) or the simulated Pix code (Pix).
 */
public record Payment(
        UUID paymentId,
        UUID cartId,
        String methodName,
        PaymentMethodType methodType,
        BigDecimal amount,
        String currency,
        PaymentStatus status,
        String cardLastDigits,
        String pixCode,
        Instant processedAt
) {
}
