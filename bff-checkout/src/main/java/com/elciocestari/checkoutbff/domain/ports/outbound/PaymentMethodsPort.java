package com.elciocestari.checkoutbff.domain.ports.outbound;

import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import java.util.List;

public interface PaymentMethodsPort {
    List<PaymentMethod> findAvailable();
}
