package com.elciocestari.checkoutbff.domain.models;

import java.util.UUID;

public record CheckoutCommand(UUID cartId, PaymentMethod paymentMethod, String lastDigits) {
}
