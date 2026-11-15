package com.elciocestari.mspayment.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.elciocestari.mspayment.entity.PaymentMethodType;
import com.elciocestari.mspayment.exception.InvalidPaymentRequestException;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaymentCommandTest {
    private static final UUID CART_ID = UUID.randomUUID();
    private static final BigDecimal AMOUNT = new BigDecimal("39.90");

    @Test
    void acceptsCardAndPixPayments() {
        assertDoesNotThrow(() -> card("4242"));
        assertDoesNotThrow(() -> new PaymentCommand(CART_ID, "Pix", PaymentMethodType.PIX, AMOUNT, "BRL", null));
    }

    @Test
    void rejectsMissingCartMethodAndType() {
        assertThrows(InvalidPaymentRequestException.class, () -> new PaymentCommand(
                null, "Cartão de Crédito", PaymentMethodType.CREDIT_CARD, AMOUNT, "BRL", "4242"));
        assertThrows(InvalidPaymentRequestException.class, () -> new PaymentCommand(
                CART_ID, " ", PaymentMethodType.CREDIT_CARD, AMOUNT, "BRL", "4242"));
        assertThrows(InvalidPaymentRequestException.class, () -> new PaymentCommand(
                CART_ID, "Cartão de Crédito", null, AMOUNT, "BRL", "4242"));
    }

    @Test
    void rejectsInvalidAmountAndCurrency() {
        assertThrows(InvalidPaymentRequestException.class, () -> new PaymentCommand(
                CART_ID, "Pix", PaymentMethodType.PIX, null, "BRL", null));
        assertThrows(InvalidPaymentRequestException.class, () -> new PaymentCommand(
                CART_ID, "Pix", PaymentMethodType.PIX, BigDecimal.ZERO, "BRL", null));
        assertThrows(InvalidPaymentRequestException.class, () -> new PaymentCommand(
                CART_ID, "Pix", PaymentMethodType.PIX, AMOUNT, "XYZ", null));
    }

    @Test
    void cardMethodsRequireExactlyFourLastDigits() {
        assertThrows(InvalidPaymentRequestException.class, () -> card(null));
        assertThrows(InvalidPaymentRequestException.class, () -> card("123"));
        assertThrows(InvalidPaymentRequestException.class, () -> card("4111111111114242"));
    }

    @Test
    void pixMustNotCarryCardData() {
        assertThrows(InvalidPaymentRequestException.class, () -> new PaymentCommand(
                CART_ID, "Pix", PaymentMethodType.PIX, AMOUNT, "BRL", "4242"));
    }

    private static PaymentCommand card(String lastDigits) {
        return new PaymentCommand(CART_ID, "Cartão de Crédito", PaymentMethodType.CREDIT_CARD, AMOUNT, "BRL", lastDigits);
    }
}
