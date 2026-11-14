package com.elciocestari.checkoutbff.domain.models;

import java.util.Objects;

public record PaymentMethod(String name, PaymentMethodType type) {
    public PaymentMethod {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
    }

    public boolean requiresCard() {
        return type.requiresCard();
    }

    public boolean matches(String requestedName) {
        return requestedName != null && name.equalsIgnoreCase(requestedName.trim());
    }
}
