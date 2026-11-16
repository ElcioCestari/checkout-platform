package com.elciocestari.mspayment.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One payment attempt, identified by the idempotency key sent by the caller. Never contains the full card number
 * or the CVV: only the last four digits (card) or the simulated Pix code (Pix).
 *
 * @param processedAt when the gateway answered; {@code null} while {@link PaymentStatus#PROCESSING}
 */
public record Payment(
        UUID paymentId,
        UUID idempotencyKey,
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
    public Payment complete(PaymentStatus result, String resultPixCode, Instant completedAt) {
        return new Payment(paymentId, idempotencyKey, cartId, methodName, methodType, amount, currency,
                result, cardLastDigits, resultPixCode, completedAt);
    }
}
