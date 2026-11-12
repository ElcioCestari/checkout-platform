package com.elciocestari.checkoutbff.domain.models;

import java.util.List;
import java.util.UUID;

public record Cart(
        UUID cartId,
        List<Product> products,
        List<PaymentMethod> paymentMethods,
        CartStatus status
) {
    public Cart {
        products = List.copyOf(products);
        paymentMethods = List.copyOf(paymentMethods);
    }

    public Cart withStatus(CartStatus newStatus) {
        return new Cart(cartId, products, paymentMethods, newStatus);
    }
}
