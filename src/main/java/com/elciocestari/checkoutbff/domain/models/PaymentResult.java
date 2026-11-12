package com.elciocestari.checkoutbff.domain.models;

public record PaymentResult(boolean approved, String lastDigits, String pixKey) {
}
