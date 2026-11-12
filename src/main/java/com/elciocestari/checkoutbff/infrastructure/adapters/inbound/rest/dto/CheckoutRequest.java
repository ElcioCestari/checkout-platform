package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto;

public record CheckoutRequest(String cartId, String paymentMethod, String lastDigits) {
}
