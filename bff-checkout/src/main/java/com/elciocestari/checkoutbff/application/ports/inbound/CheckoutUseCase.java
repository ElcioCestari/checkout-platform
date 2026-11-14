package com.elciocestari.checkoutbff.application.ports.inbound;

import com.elciocestari.checkoutbff.application.command.CheckoutCommand;
import com.elciocestari.checkoutbff.application.result.CheckoutResult;

public interface CheckoutUseCase {
    CheckoutResult execute(CheckoutCommand command);
}
