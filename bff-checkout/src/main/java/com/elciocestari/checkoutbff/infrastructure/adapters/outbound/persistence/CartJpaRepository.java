package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Status changes are conditional single {@code UPDATE ... WHERE status = ...} statements. PostgreSQL locks the row,
 * so among concurrent calls only one sees the expected state and gets 1; the others get 0.
 */
interface CartJpaRepository extends JpaRepository<CartJpaEntity, UUID> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update CartJpaEntity c
               set c.status = com.elciocestari.checkoutbff.domain.models.CartStatus.PROCESSING,
                   c.paymentAttemptKey = :attemptKey
             where c.cartId = :cartId
               and c.status = com.elciocestari.checkoutbff.domain.models.CartStatus.PENDING
            """)
    int claim(@Param("cartId") UUID cartId, @Param("attemptKey") UUID attemptKey);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update CartJpaEntity c
               set c.status = com.elciocestari.checkoutbff.domain.models.CartStatus.APPROVED
             where c.cartId = :cartId
               and c.status = com.elciocestari.checkoutbff.domain.models.CartStatus.PROCESSING
               and c.paymentAttemptKey = :attemptKey
            """)
    int approve(@Param("cartId") UUID cartId, @Param("attemptKey") UUID attemptKey);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update CartJpaEntity c
               set c.status = com.elciocestari.checkoutbff.domain.models.CartStatus.PENDING,
                   c.paymentAttemptKey = null
             where c.cartId = :cartId
               and c.status = com.elciocestari.checkoutbff.domain.models.CartStatus.PROCESSING
               and c.paymentAttemptKey = :attemptKey
            """)
    int release(@Param("cartId") UUID cartId, @Param("attemptKey") UUID attemptKey);
}
