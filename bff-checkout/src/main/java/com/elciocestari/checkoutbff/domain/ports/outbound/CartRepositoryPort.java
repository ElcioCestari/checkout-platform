package com.elciocestari.checkoutbff.domain.ports.outbound;

import com.elciocestari.checkoutbff.domain.models.Cart;
import java.util.Optional;
import java.util.UUID;

public interface CartRepositoryPort {
    void save(Cart cart);

    Optional<Cart> findById(UUID cartId);

    /**
     * PENDING → PROCESSING, recording {@code attemptKey} in the same atomic update. Among concurrent claims of the
     * same cart only one gets {@code true}.
     */
    boolean claimPayment(UUID cartId, UUID attemptKey);

    /**
     * PROCESSING → APPROVED for the attempt {@code attemptKey}. Idempotent: no-op if that attempt is already
     * approved.
     */
    void approvePayment(UUID cartId, UUID attemptKey);

    /**
     * PROCESSING → PENDING, clearing the key, only while the cart still holds {@code attemptKey}.
     *
     * @return {@code false} if the cart no longer holds that attempt (already released, or claimed again): nothing
     * is changed, so a stale request can never release someone else's attempt
     */
    boolean releasePayment(UUID cartId, UUID attemptKey);
}
