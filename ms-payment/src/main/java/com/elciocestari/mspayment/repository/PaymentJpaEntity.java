package com.elciocestari.mspayment.repository;

import com.elciocestari.mspayment.entity.Payment;
import com.elciocestari.mspayment.entity.PaymentMethodType;
import com.elciocestari.mspayment.entity.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Mapping of the {@code payment} table. Persistence detail only: the rest of the service works with the
 * {@link Payment} record. Rows are created by {@link PaymentJpaRepository#insertIfAbsent} (an
 * {@code INSERT ... ON CONFLICT DO NOTHING}), not through {@code save}.
 */
@Entity
@Table(name = "payment")
class PaymentJpaEntity {
    @Id
    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "idempotency_key", nullable = false, unique = true, updatable = false)
    private UUID idempotencyKey;

    @Column(name = "cart_id", nullable = false)
    private UUID cartId;

    @Column(name = "method_name", nullable = false)
    private String methodName;

    @Enumerated(EnumType.STRING)
    @Column(name = "method_type", nullable = false)
    private PaymentMethodType methodType;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(nullable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    @Column(name = "card_last_digits")
    private String cardLastDigits;

    @Column(name = "pix_code")
    private String pixCode;

    @Column(name = "processed_at")
    private Instant processedAt;

    protected PaymentJpaEntity() {
        // required by JPA
    }

    Payment toDomain() {
        return new Payment(paymentId, idempotencyKey, cartId, methodName, methodType, amount, currency, status,
                cardLastDigits, pixCode, processedAt);
    }
}
