package com.elciocestari.mspayment.service;

import com.elciocestari.mspayment.entity.PaymentMethodType;
import com.elciocestari.mspayment.exception.InvalidPaymentRequestException;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A payment to process. The constructor enforces the request rules: cart, positive amount, valid ISO 4217
 * currency, method, and the last four card digits only for card methods (never for Pix).
 */
public record PaymentCommand(
        UUID cartId,
        String methodName,
        PaymentMethodType methodType,
        BigDecimal amount,
        String currency,
        String cardLastDigits
) {
    private static final Pattern LAST_DIGITS = Pattern.compile("\\d{4}");

    public PaymentCommand {
        if (cartId == null) {
            throw new InvalidPaymentRequestException("cartId is required");
        }
        if (methodName == null || methodName.isBlank()) {
            throw new InvalidPaymentRequestException("method.name is required");
        }
        if (methodType == null) {
            throw new InvalidPaymentRequestException("method.type is required");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new InvalidPaymentRequestException("amount must be greater than zero");
        }
        if (currency == null || !isIsoCurrency(currency)) {
            throw new InvalidPaymentRequestException("currency must be a valid ISO 4217 code");
        }
        if (methodType.requiresCard()) {
            if (cardLastDigits == null || !LAST_DIGITS.matcher(cardLastDigits).matches()) {
                throw new InvalidPaymentRequestException("card.lastDigits must have 4 digits for " + methodType);
            }
        } else if (cardLastDigits != null) {
            throw new InvalidPaymentRequestException("card must not be sent for " + methodType);
        }
    }

    private static boolean isIsoCurrency(String code) {
        try {
            Currency.getInstance(code);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
