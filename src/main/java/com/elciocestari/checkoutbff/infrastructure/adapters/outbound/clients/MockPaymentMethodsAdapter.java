package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients;

import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentMethodType;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentMethodsPort;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class MockPaymentMethodsAdapter implements PaymentMethodsPort {
    private static final List<PaymentMethod> AVAILABLE = List.of(
            new PaymentMethod("Cartão de Crédito", PaymentMethodType.CREDIT_CARD),
            new PaymentMethod("Cartão de Débito", PaymentMethodType.DEBIT_CARD),
            new PaymentMethod("Pix", PaymentMethodType.PIX)
    );

    @Override
    public List<PaymentMethod> findAvailable() {
        return AVAILABLE;
    }
}
