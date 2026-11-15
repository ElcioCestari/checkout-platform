package com.elciocestari.msmeiospagamento.dto;

import com.elciocestari.msmeiospagamento.entity.PaymentMethod;

public record PaymentMethodResponse(String name, String type) {
    public static PaymentMethodResponse from(PaymentMethod paymentMethod) {
        return new PaymentMethodResponse(paymentMethod.name(), paymentMethod.type().name());
    }
}
