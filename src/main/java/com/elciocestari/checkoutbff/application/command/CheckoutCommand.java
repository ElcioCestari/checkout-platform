package com.elciocestari.checkoutbff.application.command;

import java.util.UUID;

public record CheckoutCommand(UUID cartId, String paymentMethodName, CardInput card) {
}
