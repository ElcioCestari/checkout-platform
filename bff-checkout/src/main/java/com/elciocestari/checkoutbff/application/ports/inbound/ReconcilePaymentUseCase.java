package com.elciocestari.checkoutbff.application.ports.inbound;

import com.elciocestari.checkoutbff.application.command.PaymentResultCommand;
import com.elciocestari.checkoutbff.application.result.ReconciliationOutcome;

/**
 * Applies to the cart a payment result reported by ms-payment, so a cart left PROCESSING (checkout timeout, BFF
 * crash, approval not recorded) is completed without the user trying again. Idempotent: the same result can be
 * applied any number of times.
 */
public interface ReconcilePaymentUseCase {
    ReconciliationOutcome execute(PaymentResultCommand command);
}
