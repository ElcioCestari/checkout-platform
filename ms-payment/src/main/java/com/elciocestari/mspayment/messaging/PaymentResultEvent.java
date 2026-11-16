package com.elciocestari.mspayment.messaging;

import com.elciocestari.mspayment.entity.Payment;
import com.elciocestari.mspayment.entity.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Announces the result of a payment attempt ({@code APPROVED} or {@code DECLINED}). Published to the
 * {@value MessagingConfiguration#EXCHANGE} exchange with routing key {@code payment.approved} or
 * {@code payment.declined}.
 * <p>
 * Consumers identify the attempt by {@code idempotencyKey} (the key sent in {@code POST /payments}). Delivery is
 * at least once, so the same {@code eventId} may arrive more than once. Contains no card data, not even the last
 * digits.
 */
public record PaymentResultEvent(
        UUID eventId,
        String eventType,
        UUID paymentId,
        UUID cartId,
        UUID idempotencyKey,
        PaymentStatus status,
        BigDecimal amount,
        String currency,
        Instant processedAt
) {
    public static PaymentResultEvent of(Payment payment) {
        if (!payment.status().completed()) {
            throw new IllegalArgumentException("Payment has no result yet: " + payment.idempotencyKey());
        }
        return new PaymentResultEvent(
                UUID.randomUUID(),
                payment.status() == PaymentStatus.APPROVED ? "PaymentApproved" : "PaymentDeclined",
                payment.paymentId(),
                payment.cartId(),
                payment.idempotencyKey(),
                payment.status(),
                payment.amount(),
                payment.currency(),
                payment.processedAt()
        );
    }

    public String routingKey() {
        return status == PaymentStatus.APPROVED ? "payment.approved" : "payment.declined";
    }
}
