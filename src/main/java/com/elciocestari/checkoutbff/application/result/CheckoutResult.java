package com.elciocestari.checkoutbff.application.result;

import com.elciocestari.checkoutbff.domain.models.Product;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CheckoutResult(
        UUID cartId,
        String status,
        Instant paidAt,
        Payment payment,
        List<Product> products
) {
    public CheckoutResult {
        products = List.copyOf(products);
    }

    public record Payment(String method, String lastDigits, BigDecimal amount, String currency) {
    }
}
