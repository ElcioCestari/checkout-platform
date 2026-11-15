package com.elciocestari.msmeiospagamento.service;

import com.elciocestari.msmeiospagamento.entity.PaymentMethod;
import com.elciocestari.msmeiospagamento.repository.PaymentMethodRepository;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class PaymentMethodService {
    private final PaymentMethodRepository paymentMethodRepository;

    public PaymentMethodService(PaymentMethodRepository paymentMethodRepository) {
        this.paymentMethodRepository = paymentMethodRepository;
    }

    public List<PaymentMethod> findAvailable() {
        return paymentMethodRepository.findAll();
    }
}
