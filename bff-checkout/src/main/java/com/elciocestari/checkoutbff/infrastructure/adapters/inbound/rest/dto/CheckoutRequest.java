package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto;

public record CheckoutRequest(String cartId, PaymentMethodRequest paymentMethod) {
    public record PaymentMethodRequest(String name, CardRequest card) {
    }

    public record CardRequest(String holderName, String number, String expiry, String cvv) {
        @Override
        public String toString() {
            return "CardRequest[holderName=***, number=***, expiry=***, cvv=***]";
        }
    }
}
