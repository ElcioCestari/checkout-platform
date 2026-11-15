package com.elciocestari.mspayment.gateway;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.elciocestari.mspayment.entity.PaymentMethodType;
import com.elciocestari.mspayment.service.PaymentCommand;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SimulatedPaymentGatewayTest {
    private final SimulatedPaymentGateway gateway = new SimulatedPaymentGateway();

    @Test
    void approvesCardsNotEndingIn0002() {
        var result = gateway.charge(card(PaymentMethodType.CREDIT_CARD, "4242"));

        assertTrue(result.approved());
        assertNull(result.pixCode());
        assertTrue(gateway.charge(card(PaymentMethodType.DEBIT_CARD, "4444")).approved());
    }

    @Test
    void declinesCardsEndingIn0002() {
        assertFalse(gateway.charge(card(PaymentMethodType.CREDIT_CARD, "0002")).approved());
        assertFalse(gateway.charge(card(PaymentMethodType.DEBIT_CARD, "0002")).approved());
    }

    @Test
    void approvesPixWithSimulatedCode() {
        var result = gateway.charge(new PaymentCommand(
                UUID.randomUUID(), "Pix", PaymentMethodType.PIX, new BigDecimal("39.90"), "BRL", null));

        assertTrue(result.approved());
        assertTrue(result.pixCode().matches("PIX-[0-9A-F]{8}"));
    }

    private static PaymentCommand card(PaymentMethodType type, String lastDigits) {
        return new PaymentCommand(UUID.randomUUID(), "Cartão", type, new BigDecimal("39.90"), "BRL", lastDigits);
    }
}
