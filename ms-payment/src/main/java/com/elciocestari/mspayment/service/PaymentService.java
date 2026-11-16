package com.elciocestari.mspayment.service;

import com.elciocestari.mspayment.entity.Payment;
import com.elciocestari.mspayment.entity.PaymentStatus;
import com.elciocestari.mspayment.exception.IdempotencyKeyConflictException;
import com.elciocestari.mspayment.exception.InvalidPaymentRequestException;
import com.elciocestari.mspayment.exception.PaymentInProgressException;
import com.elciocestari.mspayment.gateway.SimulatedPaymentGateway;
import com.elciocestari.mspayment.repository.PaymentRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Processes a payment idempotently: charges the (simulated) gateway at most once per idempotency key, records the
 * attempt and returns the result. A declined payment is a valid result, not an error.
 * <p>
 * Steps, each in its own short transaction (none is open while the gateway runs):
 * <ol>
 *   <li>register the attempt as {@code PROCESSING}; the UNIQUE key lets only one concurrent request win;</li>
 *   <li>the winner calls the gateway and records the result;</li>
 *   <li>any other request with the same key gets the recorded result, a conflict if the payment data differ,
 *   or "in progress" while the result is not recorded yet. None of them calls the gateway.</li>
 * </ol>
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

    public PaymentOutcome process(UUID idempotencyKey, PaymentCommand command) {
        if (idempotencyKey == null) {
            throw new InvalidPaymentRequestException("Idempotency-Key header is required");
        }
        Payment attempt = new Payment(
                UUID.randomUUID(),
                idempotencyKey,
                command.cartId(),
                command.methodName(),
                command.methodType(),
                command.amount(),
                command.currency(),
                PaymentStatus.PROCESSING,
                command.cardLastDigits(),
                null,
                null
        );
        if (!paymentRepository.register(attempt)) {
            return existingAttempt(idempotencyKey, command);
        }

        log.info("Charging gateway for cart {} with Idempotency-Key {}", command.cartId(), idempotencyKey);
        var result = gateway.charge(command);
        Payment payment = attempt.complete(
                result.approved() ? PaymentStatus.APPROVED : PaymentStatus.DECLINED,
                result.pixCode(),
                // PostgreSQL keeps microseconds: truncate so a replayed answer is identical to the first one
                Instant.now(clock).truncatedTo(ChronoUnit.MICROS)
        );
        paymentRepository.complete(payment);
        log.info("Payment {} for cart {} with {}: {}",
                payment.paymentId(), payment.cartId(), payment.methodType(), payment.status());
        return new PaymentOutcome(payment, false);
    }

    private PaymentOutcome existingAttempt(UUID idempotencyKey, PaymentCommand command) {
        Payment existing = paymentRepository.findByIdempotencyKey(idempotencyKey)
                .orElseThrow(() -> new IllegalStateException("Attempt vanished: " + idempotencyKey));
        if (!sameOperation(existing, command)) {
            log.warn("Idempotency-Key {} reused with different payment data (cart {})", idempotencyKey, command.cartId());
            throw new IdempotencyKeyConflictException(idempotencyKey);
        }
        if (!existing.status().completed()) {
            log.info("Payment with Idempotency-Key {} is still processing", idempotencyKey);
            throw new PaymentInProgressException(idempotencyKey);
        }
        log.info("Replaying payment {} for Idempotency-Key {}: {}",
                existing.paymentId(), idempotencyKey, existing.status());
        return new PaymentOutcome(existing, true);
    }

    /** Compares the fields that define the operation; none of them is sensitive card data. */
    private static boolean sameOperation(Payment existing, PaymentCommand command) {
        return existing.cartId().equals(command.cartId())
                && existing.amount().compareTo(command.amount()) == 0
                && existing.currency().equals(command.currency())
                && existing.methodType() == command.methodType()
                && existing.methodName().equals(command.methodName())
                && Objects.equals(existing.cardLastDigits(), command.cardLastDigits());
    }
}
