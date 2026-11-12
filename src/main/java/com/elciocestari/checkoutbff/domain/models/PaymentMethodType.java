package com.elciocestari.checkoutbff.domain.models;

public enum PaymentMethodType {
    CREDIT_CARD,
    DEBIT_CARD,
    PIX;

    public boolean requiresCard() {
        return this != PIX;
    }
}
