package com.elciocestari.msmeiospagamento.repository;

import com.elciocestari.msmeiospagamento.entity.PaymentMethod;
import java.util.List;

/**
 * Acesso aos meios de pagamento. Hoje em memória; é o ponto de troca para PostgreSQL.
 */
public interface PaymentMethodRepository {
    List<PaymentMethod> findAll();
}
