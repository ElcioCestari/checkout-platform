package com.elciocestari.mspayment.service;

import com.elciocestari.mspayment.entity.Payment;
import com.elciocestari.mspayment.entity.PaymentStatus;
import com.elciocestari.mspayment.gateway.SimulatedPaymentGateway;
import com.elciocestari.mspayment.repository.PaymentRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Processes a payment: charges the (simulated) gateway, records the attempt and returns the result.
 * A declined payment is a valid result, not an error.
 */
@Service
public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final SimulatedPaymentGateway gateway;
    private final PaymentRepository paymentRepository;
    private final Clock clock;

    public PaymentService(SimulatedPaymentGateway gateway, PaymentRepository paymentRepository, Clock clock) {
        this.gateway = gateway;
        this.paymentRepository = paymentRepository;
        this.clock = clock;
    }

    public Payment process(PaymentCommand command) {
        var result = gateway.charge(command);
        Payment payment = new Payment(
                UUID.randomUUID(),
                command.cartId(),
                command.methodName(),
                command.methodType(),
                command.amount(),
                command.currency(),
                result.approved() ? PaymentStatus.APPROVED : PaymentStatus.DECLINED,
                command.cardLastDigits(),
                result.pixCode(),
                Instant.now(clock)
        );
        paymentRepository.save(payment);
        log.info("Payment {} for cart {} with {}: {}",
                payment.paymentId(), payment.cartId(), payment.methodType(), payment.status());
        return payment;
    }
}
