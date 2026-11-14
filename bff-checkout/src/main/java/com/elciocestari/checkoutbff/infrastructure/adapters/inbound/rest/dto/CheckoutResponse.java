package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto;

import com.elciocestari.checkoutbff.application.result.CheckoutResult;
import com.elciocestari.checkoutbff.domain.models.Product;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CheckoutResponse(
        UUID cartId,
        String status,
        Instant paidAt,
        PaymentResponse payment,
        List<ProductResponse> products
) {
    public static CheckoutResponse from(CheckoutResult result) {
        var payment = result.payment();
        return new CheckoutResponse(
                result.cartId(),
                result.status(),
                result.paidAt(),
                new PaymentResponse(payment.method(), payment.lastDigits(), payment.amount(), payment.currency()),
                result.products().stream().map(ProductResponse::from).toList()
        );
    }

    public record PaymentResponse(String method, String lastDigits, BigDecimal amount, String currency) {
    }

    public record ProductResponse(String slug, String name, BigDecimal price) {
        private static ProductResponse from(Product product) {
            return new ProductResponse(product.slug(), product.name(), product.price());
        }
    }
}
