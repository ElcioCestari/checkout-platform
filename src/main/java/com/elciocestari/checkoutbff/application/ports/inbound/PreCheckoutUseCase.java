package com.elciocestari.checkoutbff.application.ports.inbound;

import com.elciocestari.checkoutbff.application.command.PreCheckoutCommand;
import com.elciocestari.checkoutbff.application.result.PreCheckoutResult;

public interface PreCheckoutUseCase {
    PreCheckoutResult execute(PreCheckoutCommand command);
}
