package com.elciocestari.mspayment.messaging;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.QueryHints;

interface PaymentOutboxJpaRepository extends JpaRepository<PaymentOutboxJpaEntity, UUID> {

    /**
     * Pending events, oldest first, locked for this transaction ({@code FOR UPDATE}). Lock timeout {@code -2} is
     * Hibernate's {@code SKIP LOCKED}: rows already locked by another instance's publisher are skipped instead of
     * waited for.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    List<PaymentOutboxJpaEntity> findByPublishedAtIsNullOrderByCreatedAtAsc(Limit limit);
}
