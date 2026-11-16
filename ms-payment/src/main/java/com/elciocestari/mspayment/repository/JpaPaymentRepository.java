package com.elciocestari.mspayment.repository;

import com.elciocestari.mspayment.entity.Payment;
import com.elciocestari.mspayment.messaging.PaymentOutbox;
import com.elciocestari.mspayment.messaging.PaymentResultEvent;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Payment attempts stored in PostgreSQL (schema in {@code db/migration}).
 * <p>
 * {@code @Component} instead of {@code @Repository}: database errors are already translated by Spring Data, and
 * {@code @Repository} would also wrap this class's own {@code IllegalStateException} in a Spring one.
 */
@Component
public class JpaPaymentRepository implements PaymentRepository {
    private final PaymentJpaRepository jpaRepository;
    private final PaymentOutbox outbox;

    JpaPaymentRepository(PaymentJpaRepository jpaRepository, PaymentOutbox outbox) {
        this.jpaRepository = jpaRepository;
        this.outbox = outbox;
    }

    @Override
    @Transactional
    public boolean register(Payment attempt) {
        return jpaRepository.insertIfAbsent(
                attempt.paymentId(),
                attempt.idempotencyKey(),
                attempt.cartId(),
                attempt.methodName(),
                attempt.methodType().name(),
                attempt.amount(),
                attempt.currency(),
                attempt.cardLastDigits()
        ) == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Payment> findByIdempotencyKey(UUID idempotencyKey) {
        return jpaRepository.findByIdempotencyKey(idempotencyKey).map(PaymentJpaEntity::toDomain);
    }

    @Override
    @Transactional
    public void complete(Payment completed) {
        int updated = jpaRepository.complete(
                completed.idempotencyKey(), completed.status(), completed.pixCode(), completed.processedAt()
        );
        if (updated != 1) {
            throw new IllegalStateException("Payment attempt is not PROCESSING: " + completed.idempotencyKey());
        }
        // same transaction: the result is never recorded without the event that announces it, nor the other way
        outbox.add(PaymentResultEvent.of(completed));
    }
}
