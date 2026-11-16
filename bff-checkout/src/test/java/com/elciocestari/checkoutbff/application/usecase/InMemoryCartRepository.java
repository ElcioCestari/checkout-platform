package com.elciocestari.checkoutbff.application.usecase;

import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Cart repository with the same conditional transitions as the real one, for the use case tests. */
class InMemoryCartRepository implements CartRepositoryPort {
    private final Map<UUID, Cart> carts = new HashMap<>();
    boolean failOnApprove;

    @Override
    public void save(Cart cart) {
        carts.put(cart.cartId(), cart);
    }

    @Override
    public Optional<Cart> findById(UUID cartId) {
        return Optional.ofNullable(carts.get(cartId));
    }

    @Override
    public boolean claimPayment(UUID cartId, UUID attemptKey) {
        Cart cart = carts.get(cartId);
        if (cart == null || cart.status() != CartStatus.PENDING) {
            return false;
        }
        carts.put(cartId, cart.withPaymentAttempt(CartStatus.PROCESSING, attemptKey));
        return true;
    }

    @Override
    public void approvePayment(UUID cartId, UUID attemptKey) {
        if (failOnApprove) {
            throw new IllegalStateException("database unavailable");
        }
        Cart cart = carts.get(cartId);
        if (cart != null && cart.status() == CartStatus.APPROVED && attemptKey.equals(cart.paymentAttemptKey())) {
            return; // same attempt already approved, as in JpaCartRepository
        }
        if (cart == null || cart.status() != CartStatus.PROCESSING || !attemptKey.equals(cart.paymentAttemptKey())) {
            throw new IllegalStateException("Invalid cart status transition");
        }
        carts.put(cartId, cart.withStatus(CartStatus.APPROVED));
    }

    @Override
    public boolean releasePayment(UUID cartId, UUID attemptKey) {
        Cart cart = carts.get(cartId);
        if (cart == null || cart.status() != CartStatus.PROCESSING || !attemptKey.equals(cart.paymentAttemptKey())) {
            return false;
        }
        carts.put(cartId, cart.withPaymentAttempt(CartStatus.PENDING, null));
        return true;
    }

    CartStatus status(UUID cartId) {
        return carts.get(cartId).status();
    }
}
