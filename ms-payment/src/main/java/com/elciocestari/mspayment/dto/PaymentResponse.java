package com.elciocestari.mspayment.dto;

import com.elciocestari.mspayment.entity.Payment;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Result of {@code POST /payments}. {@code status} is {@code APPROVED} or {@code DECLINED}; {@code lastDigits}
 * is filled for cards and {@code pixCode} for approved Pix payments.
 */
public record PaymentResponse(
        UUID paymentId,
        UUID cartId,
        String status,
        String method,
        BigDecimal amount,
        String currency,
        String lastDigits,
        String pixCode,
        Instant processedAt
) {
    public static PaymentResponse from(Payment payment) {
        return new PaymentResponse(
                payment.paymentId(),
                payment.cartId(),
                payment.status().name(),
                payment.methodName(),
                payment.amount(),
                payment.currency(),
                payment.cardLastDigits(),
                payment.pixCode(),
                payment.processedAt()
        );
    }
}
