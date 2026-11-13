package com.elciocestari.checkoutbff.application.result;

import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.Product;
import java.util.List;
import java.util.UUID;

public record PreCheckoutResult(UUID cartId, List<Product> products, List<PaymentMethod> paymentMethods) {
    public PreCheckoutResult {
        products = List.copyOf(products);
        paymentMethods = List.copyOf(paymentMethods);
    }
}
