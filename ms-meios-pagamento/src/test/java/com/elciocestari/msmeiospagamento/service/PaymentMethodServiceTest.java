package com.elciocestari.msmeiospagamento.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.elciocestari.msmeiospagamento.entity.PaymentMethod;
import com.elciocestari.msmeiospagamento.entity.PaymentMethodType;
import com.elciocestari.msmeiospagamento.repository.InMemoryPaymentMethodRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaymentMethodServiceTest {
    private final PaymentMethodService service = new PaymentMethodService(new InMemoryPaymentMethodRepository());

    @Test
    void returnsAcceptedPaymentMethodsInDisplayOrder() {
        List<PaymentMethod> paymentMethods = service.findAvailable();

        assertEquals(List.of(
                new PaymentMethod("Cartão de Crédito", PaymentMethodType.CREDIT_CARD),
                new PaymentMethod("Cartão de Débito", PaymentMethodType.DEBIT_CARD),
                new PaymentMethod("Pix", PaymentMethodType.PIX)
        ), paymentMethods);
    }
}
