package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto;

import com.elciocestari.checkoutbff.application.result.PreCheckoutResult;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.Product;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record PreCheckoutResponse(UUID cartId, List<ProductResponse> products, List<PaymentMethodResponse> paymentMethods) {
    public static PreCheckoutResponse from(PreCheckoutResult result) {
        return new PreCheckoutResponse(
                result.cartId(),
                result.products().stream().map(ProductResponse::from).toList(),
                result.paymentMethods().stream().map(PaymentMethodResponse::from).toList()
        );
    }

    public record ProductResponse(String slug, String name, String description, BigDecimal price, String currency) {
        private static ProductResponse from(Product product) {
            return new ProductResponse(
                    product.slug(), product.name(), product.description(), product.price(), product.currency()
            );
        }
    }

    public record PaymentMethodResponse(String name) {
        private static PaymentMethodResponse from(PaymentMethod paymentMethod) {
            return new PaymentMethodResponse(paymentMethod.name());
        }
    }
}
