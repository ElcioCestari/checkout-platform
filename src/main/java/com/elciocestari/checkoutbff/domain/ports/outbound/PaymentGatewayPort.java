package com.elciocestari.checkoutbff.domain.ports.outbound;

import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentResult;
import java.math.BigDecimal;
import java.util.List;

public interface PaymentGatewayPort {
    List<PaymentMethod> getAvailablePaymentMethods();

    PaymentResult processPayment(PaymentMethod paymentMethod, BigDecimal amount, String lastDigits);
}
