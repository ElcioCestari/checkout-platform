package com.elciocestari.checkoutbff.domain.ports.outbound;

import com.elciocestari.checkoutbff.domain.exceptions.PaymentNotConfirmedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentServiceUnavailableException;
import com.elciocestari.checkoutbff.domain.models.PaymentOrder;
import com.elciocestari.checkoutbff.domain.models.PaymentResult;

public interface PaymentGatewayPort {
    /**
     * Charges the order. A declined payment is a normal result ({@code approved == false}), not an exception.
     *
     * @throws PaymentServiceUnavailableException the payment was certainly not processed (safe to try again)
     * @throws PaymentNotConfirmedException       the outcome is unknown: the payment may have been processed
     */
    PaymentResult processPayment(PaymentOrder order);
}
