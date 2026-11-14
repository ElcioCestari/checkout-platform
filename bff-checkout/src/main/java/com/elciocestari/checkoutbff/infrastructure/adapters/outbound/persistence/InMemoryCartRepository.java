package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.persistence;

import com.elciocestari.checkoutbff.domain.exceptions.CartNotFoundException;
import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Repository;

@Repository
public class InMemoryCartRepository implements CartRepositoryPort {
    private final ConcurrentHashMap<UUID, Cart> carts = new ConcurrentHashMap<>();

    @Override
    public void save(Cart cart) {
        carts.put(cart.cartId(), cart);
    }

    @Override
    public Optional<Cart> findById(UUID cartId) {
        return Optional.ofNullable(carts.get(cartId));
    }

    @Override
    public boolean claimPayment(UUID cartId) {
        AtomicBoolean claimed = new AtomicBoolean(false);
        carts.computeIfPresent(cartId, (id, cart) -> {
            if (cart.status() == CartStatus.PENDING) {
                claimed.set(true);
                return cart.withStatus(CartStatus.PROCESSING);
            }
            return cart;
        });
        return claimed.get();
    }

    @Override
    public void approvePayment(UUID cartId) {
        updateStatus(cartId, CartStatus.PROCESSING, CartStatus.APPROVED);
    }

    @Override
    public void releasePayment(UUID cartId) {
        updateStatus(cartId, CartStatus.PROCESSING, CartStatus.PENDING);
    }

    private void updateStatus(UUID cartId, CartStatus expected, CartStatus next) {
        carts.compute(cartId, (id, cart) -> {
            if (cart == null) {
                throw new CartNotFoundException(cartId);
            }
            if (cart.status() != expected) {
                throw new IllegalStateException("Invalid cart status transition");
            }
            return cart.withStatus(next);
        });
    }
}
