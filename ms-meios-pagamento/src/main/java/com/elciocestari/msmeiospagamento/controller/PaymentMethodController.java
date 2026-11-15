package com.elciocestari.msmeiospagamento.controller;

import com.elciocestari.msmeiospagamento.dto.PaymentMethodResponse;
import com.elciocestari.msmeiospagamento.service.PaymentMethodService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/payment-methods")
public class PaymentMethodController {
    private final PaymentMethodService paymentMethodService;

    public PaymentMethodController(PaymentMethodService paymentMethodService) {
        this.paymentMethodService = paymentMethodService;
    }

    @GetMapping
    public List<PaymentMethodResponse> findAvailable() {
        return paymentMethodService.findAvailable().stream()
                .map(PaymentMethodResponse::from)
                .toList();
    }
}
