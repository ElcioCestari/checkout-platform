package com.elciocestari.checkoutbff.domain.ports.outbound;

import com.elciocestari.checkoutbff.domain.models.PaymentCard;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentResult;
import java.math.BigDecimal;

public interface PaymentGatewayPort {
    /**
     * @param card sanitized card data, or {@code null} for methods that do not require a card (Pix)
     */
    PaymentResult processPayment(PaymentMethod paymentMethod, BigDecimal amount, PaymentCard card);
}
