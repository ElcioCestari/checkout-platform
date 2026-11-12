package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto;

import com.elciocestari.checkoutbff.domain.models.CheckoutResult;
import java.util.UUID;

public record CheckoutResponse(UUID cartId, String status, String lastDigits, String pixKey) {
    public static CheckoutResponse from(CheckoutResult result) {
        return new CheckoutResponse(result.cartId(), result.status(), result.lastDigits(), result.pixKey());
    }
}
