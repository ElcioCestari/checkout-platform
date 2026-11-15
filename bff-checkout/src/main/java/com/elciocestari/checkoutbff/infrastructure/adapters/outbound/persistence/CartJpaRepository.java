package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.persistence;

import com.elciocestari.checkoutbff.domain.models.CartStatus;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface CartJpaRepository extends JpaRepository<CartJpaEntity, UUID> {

    /**
     * Conditional status change in a single {@code UPDATE ... WHERE status = :expected}. PostgreSQL locks the row,
     * so among concurrent calls only one sees the expected status and gets 1; the others get 0.
     *
     * @return number of updated rows (0 or 1)
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CartJpaEntity c set c.status = :next where c.cartId = :cartId and c.status = :expected")
    int updateStatus(
            @Param("cartId") UUID cartId,
            @Param("expected") CartStatus expected,
            @Param("next") CartStatus next
    );
}
