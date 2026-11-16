package com.elciocestari.mspayment.repository;

import com.elciocestari.mspayment.entity.Payment;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores the payment attempts. Implemented in PostgreSQL by {@link JpaPaymentRepository}.
 * Each method is its own short transaction: none stays open while the gateway runs.
 */
public interface PaymentRepository {
    /**
     * Registers a {@code PROCESSING} attempt unless one with the same idempotency key already exists. Atomic: among
     * concurrent calls with the same key, exactly one gets {@code true}.
     *
     * @return {@code true} if this call created the attempt (and owns its processing)
     */
    boolean register(Payment attempt);

    Optional<Payment> findByIdempotencyKey(UUID idempotencyKey);

    /**
     * Records the gateway result of an attempt still {@code PROCESSING} and, in the same transaction, the
     * {@code PaymentResultEvent} that announces it (transactional outbox). Called once per attempt: a replayed
     * request does not complete it again, so it never produces a second event.
     */
    void complete(Payment completed);
}
