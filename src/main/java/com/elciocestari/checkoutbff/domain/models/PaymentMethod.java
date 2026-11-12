package com.elciocestari.checkoutbff.domain.models;

import java.util.Arrays;

public enum PaymentMethod {
    CREDIT_CARD("Cartão de Crédito"),
    DEBIT_CARD("Cartão de Débito"),
    PIX("Pix");

    private final String displayName;

    PaymentMethod(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public static PaymentMethod fromCode(String code) {
        return Arrays.stream(values())
                .filter(method -> method.name().equalsIgnoreCase(code))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Invalid payment method"));
    }
}
