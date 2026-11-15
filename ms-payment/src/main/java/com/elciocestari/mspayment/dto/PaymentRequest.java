package com.elciocestari.mspayment.dto;

import java.math.BigDecimal;

/**
 * HTTP contract of {@code POST /payments}. The card carries only the last four digits: the full number and
 * the CVV never reach this service.
 */
public record PaymentRequest(String cartId, BigDecimal amount, String currency, Method method, Card card) {
    public record Method(String name, String type) {
    }

    public record Card(String lastDigits) {
    }
}
