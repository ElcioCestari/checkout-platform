package com.elciocestari.mspayment.repository;

import com.elciocestari.mspayment.entity.Payment;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Payment attempts stored in PostgreSQL (schema in {@code db/migration}).
 */
@Repository
public class JpaPaymentRepository implements PaymentRepository {
    private final PaymentJpaRepository jpaRepository;

    JpaPaymentRepository(PaymentJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    @Transactional
    public void save(Payment payment) {
        jpaRepository.save(PaymentJpaEntity.from(payment));
    }
}
