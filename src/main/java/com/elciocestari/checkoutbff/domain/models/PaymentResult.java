package com.elciocestari.checkoutbff.domain.models;

/**
 * @param lastDigits last four card digits, or the simulated Pix code for Pix payments
 */
public record PaymentResult(boolean approved, String lastDigits) {
}
