package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients;

import com.elciocestari.checkoutbff.domain.models.PaymentCard;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentResult;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentGatewayPort;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class MockPaymentGatewayAdapter implements PaymentGatewayPort {
    private static final String DECLINED_CARD_DIGITS = "0002";

    @Override
    public PaymentResult processPayment(PaymentMethod paymentMethod, BigDecimal amount, PaymentCard card) {
        if (!paymentMethod.requiresCard()) {
            return new PaymentResult(true, simulatedPixCode());
        }
        if (DECLINED_CARD_DIGITS.equals(card.lastDigits())) {
            return new PaymentResult(false, null);
        }
        return new PaymentResult(true, card.lastDigits());
    }

    private static String simulatedPixCode() {
        return "PIX-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }
}
