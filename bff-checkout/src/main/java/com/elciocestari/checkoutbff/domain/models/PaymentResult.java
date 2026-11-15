package com.elciocestari.checkoutbff.domain.models;

import java.time.Instant;

/**
 * @param lastDigits  last four card digits, or the simulated Pix code for Pix payments
 * @param processedAt when the payment service processed the payment
 */
public record PaymentResult(boolean approved, String lastDigits, Instant processedAt) {
}
