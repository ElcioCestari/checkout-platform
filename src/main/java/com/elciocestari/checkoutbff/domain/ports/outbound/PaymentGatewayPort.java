package com.elciocestari.checkoutbff.domain.ports.outbound;

import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentResult;
import java.math.BigDecimal;

public interface PaymentGatewayPort {
    PaymentResult processPayment(PaymentMethod paymentMethod, BigDecimal amount, String lastDigits);
}
