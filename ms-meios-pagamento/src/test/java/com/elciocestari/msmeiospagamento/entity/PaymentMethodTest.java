package com.elciocestari.msmeiospagamento.entity;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class PaymentMethodTest {
    @Test
    void createsValidPaymentMethod() {
        assertDoesNotThrow(() -> new PaymentMethod("Pix", PaymentMethodType.PIX));
    }

    @Test
    void rejectsMissingName() {
        assertThrows(IllegalArgumentException.class, () -> new PaymentMethod(null, PaymentMethodType.PIX));
        assertThrows(IllegalArgumentException.class, () -> new PaymentMethod(" ", PaymentMethodType.PIX));
    }

    @Test
    void rejectsMissingType() {
        assertThrows(IllegalArgumentException.class, () -> new PaymentMethod("Pix", null));
    }
}
