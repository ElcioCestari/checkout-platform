package com.elciocestari.checkoutbff.domain.models;

import java.util.UUID;

public record CheckoutCommand(UUID cartId, String paymentMethodName, String lastDigits) {
}
