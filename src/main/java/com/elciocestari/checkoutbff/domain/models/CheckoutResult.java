package com.elciocestari.checkoutbff.domain.models;

import java.util.UUID;

public record CheckoutResult(UUID cartId, String status, String lastDigits, String pixKey) {
}
