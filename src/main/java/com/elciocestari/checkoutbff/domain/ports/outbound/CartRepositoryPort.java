package com.elciocestari.checkoutbff.domain.ports.outbound;

import com.elciocestari.checkoutbff.domain.models.Cart;
import java.util.Optional;
import java.util.UUID;

public interface CartRepositoryPort {
    void save(Cart cart);

    Optional<Cart> findById(UUID cartId);

    boolean claimPayment(UUID cartId);

    void approvePayment(UUID cartId);

    void releasePayment(UUID cartId);
}
