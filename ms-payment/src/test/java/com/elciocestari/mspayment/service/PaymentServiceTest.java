package com.elciocestari.mspayment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.elciocestari.mspayment.entity.Payment;
import com.elciocestari.mspayment.entity.PaymentMethodType;
import com.elciocestari.mspayment.entity.PaymentStatus;
import com.elciocestari.mspayment.gateway.SimulatedPaymentGateway;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaymentServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-15T12:00:00Z");

    private final List<Payment> saved = new ArrayList<>();
    private final PaymentService service = new PaymentService(
            new SimulatedPaymentGateway(), saved::add, Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void approvedCardPaymentIsRecordedWithLastDigitsOnly() {
        UUID cartId = UUID.randomUUID();

        Payment payment = service.process(new PaymentCommand(
                cartId, "Cartão de Crédito", PaymentMethodType.CREDIT_CARD, new BigDecimal("39.90"), "BRL", "4242"));

        assertEquals(PaymentStatus.APPROVED, payment.status());
        assertEquals(cartId, payment.cartId());
        assertEquals(new BigDecimal("39.90"), payment.amount());
        assertEquals("4242", payment.cardLastDigits());
        assertNull(payment.pixCode());
        assertEquals(NOW, payment.processedAt());
        assertEquals(List.of(payment), saved);
    }

    @Test
    void declinedCardPaymentIsAlsoRecorded() {
        Payment payment = service.process(new PaymentCommand(
                UUID.randomUUID(), "Cartão de Débito", PaymentMethodType.DEBIT_CARD, new BigDecimal("19.90"), "BRL", "0002"));

        assertEquals(PaymentStatus.DECLINED, payment.status());
        assertEquals(List.of(payment), saved);
    }

    @Test
    void approvedPixPaymentHasSimulatedCode() {
        Payment payment = service.process(new PaymentCommand(
                UUID.randomUUID(), "Pix", PaymentMethodType.PIX, new BigDecimal("59.90"), "BRL", null));

        assertEquals(PaymentStatus.APPROVED, payment.status());
        assertNull(payment.cardLastDigits());
        assertTrue(payment.pixCode().matches("PIX-[0-9A-F]{8}"));
    }
}
