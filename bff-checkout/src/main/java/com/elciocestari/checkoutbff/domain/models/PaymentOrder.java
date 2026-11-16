package com.elciocestari.checkoutbff.domain.models;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * What the BFF asks the payment service to charge. Amount and currency come from the persisted cart, never from
 * the frontend request.
 *
 * @param card           sanitized card data (no full number, no CVV), or {@code null} for methods without card (Pix)
 * @param idempotencyKey key of the payment attempt, persisted in the cart; the same for every repetition of the
 *                       attempt, so the payment service charges it at most once
 */
public record PaymentOrder(
        UUID cartId,
        PaymentMethod paymentMethod,
        BigDecimal amount,
        String currency,
        PaymentCard card,
        UUID idempotencyKey
) {
}
