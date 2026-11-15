package com.elciocestari.mspayment.repository;

import com.elciocestari.mspayment.entity.Payment;

/**
 * Stores the payment attempts. Implemented in PostgreSQL by {@link JpaPaymentRepository}.
 */
public interface PaymentRepository {
    void save(Payment payment);
}
