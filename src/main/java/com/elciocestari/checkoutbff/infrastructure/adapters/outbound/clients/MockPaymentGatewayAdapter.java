package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients;

import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentResult;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentGatewayPort;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class MockPaymentGatewayAdapter implements PaymentGatewayPort {
    private static final String DECLINED_CARD_DIGITS = "0002";

    @Override
    public List<PaymentMethod> getAvailablePaymentMethods() {
        return List.of(PaymentMethod.CREDIT_CARD, PaymentMethod.DEBIT_CARD, PaymentMethod.PIX);
    }

    @Override
    public PaymentResult processPayment(PaymentMethod paymentMethod, BigDecimal amount, String lastDigits) {
        if (paymentMethod != PaymentMethod.PIX && DECLINED_CARD_DIGITS.equals(lastDigits)) {
            return new PaymentResult(false, null, null);
        }
        if (paymentMethod == PaymentMethod.PIX) {
            return new PaymentResult(true, null, "checkout+" + UUID.randomUUID() + "@pix.example");
        }
        return new PaymentResult(true, lastDigits, null);
    }
}
