package com.elciocestari.checkoutbff.domain.models;

import java.time.YearMonth;

/**
 * Sanitized card representation: keeps only what may be safely kept (holder, last four digits
 * and expiry). The full number and the CVV are validated and discarded.
 */
public record PaymentCard(String holderName, String lastDigits, YearMonth expiry) {
}
