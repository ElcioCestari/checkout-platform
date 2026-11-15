package com.elciocestari.msmeiospagamento.repository;

import com.elciocestari.msmeiospagamento.entity.PaymentMethod;
import com.elciocestari.msmeiospagamento.entity.PaymentMethodType;
import java.util.List;
import org.springframework.stereotype.Repository;

/**
 * Meios de pagamento em memória. A ordem da lista é a ordem de exibição no frontend.
 */
@Repository
public class InMemoryPaymentMethodRepository implements PaymentMethodRepository {
    private final List<PaymentMethod> paymentMethods = List.of(
            new PaymentMethod("Cartão de Crédito", PaymentMethodType.CREDIT_CARD),
            new PaymentMethod("Cartão de Débito", PaymentMethodType.DEBIT_CARD),
            new PaymentMethod("Pix", PaymentMethodType.PIX)
    );

    @Override
    public List<PaymentMethod> findAll() {
        return paymentMethods;
    }
}
