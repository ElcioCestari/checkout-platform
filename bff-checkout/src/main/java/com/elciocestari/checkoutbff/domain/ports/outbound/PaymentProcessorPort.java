package com.elciocestari.checkoutbff.domain.ports.outbound;

import com.elciocestari.checkoutbff.domain.exceptions.PaymentNotConfirmedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentServiceUnavailableException;
import com.elciocestari.checkoutbff.domain.models.PaymentOrder;
import com.elciocestari.checkoutbff.domain.models.PaymentResult;

/**
 * Processes the payment of a cart. Implemented by the ms-payment HTTP client; the payment gateway itself (simulated)
 * is an internal detail of ms-payment.
 */
public interface PaymentProcessorPort {
    /**
     * Charges the order. A declined payment is a normal result ({@code approved == false}), not an exception.
     *
     * @throws PaymentServiceUnavailableException the payment was certainly not processed (safe to try again)
     * @throws PaymentNotConfirmedException       the outcome is unknown: the payment may have been processed
     */
    PaymentResult processPayment(PaymentOrder order);
}
