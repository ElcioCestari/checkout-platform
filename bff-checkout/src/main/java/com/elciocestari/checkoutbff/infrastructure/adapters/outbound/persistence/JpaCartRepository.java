package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.persistence;

import com.elciocestari.checkoutbff.domain.exceptions.CartNotFoundException;
import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Carts stored in PostgreSQL (schema in {@code db/migration}).
 * <p>
 * Each method is its own short transaction. The checkout use case is deliberately not transactional: the claim
 * must be committed (and visible to concurrent requests) before the payment service is called, and no database
 * transaction stays open while the payment is processed.
 * <p>
 * {@code @Component} instead of {@code @Repository}: database errors are already translated by Spring Data, and
 * {@code @Repository} would also wrap this class's own exceptions ({@code IllegalStateException}) in Spring ones.
 */
@Component
public class JpaCartRepository implements CartRepositoryPort {
    private final CartJpaRepository jpaRepository;

    JpaCartRepository(CartJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    @Transactional
    public void save(Cart cart) {
        jpaRepository.save(CartJpaEntity.from(cart));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Cart> findById(UUID cartId) {
        return jpaRepository.findById(cartId).map(CartJpaEntity::toDomain);
    }

    /**
     * PENDING → PROCESSING. Only one of several concurrent checkouts of the same cart gets {@code true}.
     */
    @Override
    @Transactional
    public boolean claimPayment(UUID cartId) {
        return jpaRepository.updateStatus(cartId, CartStatus.PENDING, CartStatus.PROCESSING) == 1;
    }

    @Override
    @Transactional
    public void approvePayment(UUID cartId) {
        updateStatus(cartId, CartStatus.PROCESSING, CartStatus.APPROVED);
    }

    @Override
    @Transactional
    public void releasePayment(UUID cartId) {
        updateStatus(cartId, CartStatus.PROCESSING, CartStatus.PENDING);
    }

    private void updateStatus(UUID cartId, CartStatus expected, CartStatus next) {
        if (jpaRepository.updateStatus(cartId, expected, next) == 1) {
            return;
        }
        if (!jpaRepository.existsById(cartId)) {
            throw new CartNotFoundException(cartId);
        }
        throw new IllegalStateException("Invalid cart status transition");
    }
}
