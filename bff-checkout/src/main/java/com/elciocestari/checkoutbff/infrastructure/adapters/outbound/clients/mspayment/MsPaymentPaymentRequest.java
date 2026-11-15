package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.mspayment;

import com.elciocestari.checkoutbff.domain.models.PaymentOrder;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * HTTP contract of {@code POST /payments} in ms-payment. Owned by the BFF; never shared with the service.
 * Only the last four card digits are sent: the full number and the CVV never leave the BFF.
 */
record MsPaymentPaymentRequest(UUID cartId, BigDecimal amount, String currency, Method method, Card card) {
    record Method(String name, String type) {
    }

    record Card(String lastDigits) {
    }

    static MsPaymentPaymentRequest from(PaymentOrder order) {
        return new MsPaymentPaymentRequest(
                order.cartId(),
                order.amount(),
                order.currency(),
                new Method(order.paymentMethod().name(), order.paymentMethod().type().name()),
                order.card() == null ? null : new Card(order.card().lastDigits())
        );
    }
}
