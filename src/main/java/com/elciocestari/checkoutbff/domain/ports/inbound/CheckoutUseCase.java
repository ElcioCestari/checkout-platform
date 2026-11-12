package com.elciocestari.checkoutbff.domain.ports.inbound;

import com.elciocestari.checkoutbff.domain.models.CheckoutCommand;
import com.elciocestari.checkoutbff.domain.models.CheckoutResult;

public interface CheckoutUseCase {
    CheckoutResult execute(CheckoutCommand command);
}
