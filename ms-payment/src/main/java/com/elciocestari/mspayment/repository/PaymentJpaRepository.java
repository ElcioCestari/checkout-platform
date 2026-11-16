package com.elciocestari.mspayment.repository;

import com.elciocestari.mspayment.entity.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PaymentJpaRepository extends JpaRepository<PaymentJpaEntity, UUID> {

    /**
     * Inserts the attempt unless the idempotency key is taken. The UNIQUE constraint decides: a concurrent insert of
     * the same key waits for the first one to commit and then does nothing.
     *
     * @return 1 if inserted, 0 if the key already existed
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            insert into payment (payment_id, idempotency_key, cart_id, method_name, method_type, amount, currency,
                                 status, card_last_digits)
            values (:paymentId, :idempotencyKey, :cartId, :methodName, :methodType, :amount, :currency,
                    'PROCESSING', :cardLastDigits)
            on conflict (idempotency_key) do nothing
            """)
    int insertIfAbsent(
            @Param("paymentId") UUID paymentId,
            @Param("idempotencyKey") UUID idempotencyKey,
            @Param("cartId") UUID cartId,
            @Param("methodName") String methodName,
            @Param("methodType") String methodType,
            @Param("amount") BigDecimal amount,
            @Param("currency") String currency,
            @Param("cardLastDigits") String cardLastDigits
    );

    Optional<PaymentJpaEntity> findByIdempotencyKey(UUID idempotencyKey);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PaymentJpaEntity p set p.status = :status, p.pixCode = :pixCode, p.processedAt = :processedAt
            where p.idempotencyKey = :idempotencyKey
              and p.status = com.elciocestari.mspayment.entity.PaymentStatus.PROCESSING
            """)
    int complete(
            @Param("idempotencyKey") UUID idempotencyKey,
            @Param("status") PaymentStatus status,
            @Param("pixCode") String pixCode,
            @Param("processedAt") Instant processedAt
    );
}
