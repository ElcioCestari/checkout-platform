package com.elciocestari.mspayment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.elciocestari.mspayment.entity.Payment;
import com.elciocestari.mspayment.entity.PaymentMethodType;
import com.elciocestari.mspayment.entity.PaymentStatus;
import com.elciocestari.mspayment.exception.IdempotencyKeyConflictException;
import com.elciocestari.mspayment.exception.InvalidPaymentRequestException;
import com.elciocestari.mspayment.exception.PaymentInProgressException;
import com.elciocestari.mspayment.gateway.SimulatedPaymentGateway;
import com.elciocestari.mspayment.repository.PaymentRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PaymentServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-15T12:00:00Z");

    private final InMemoryPaymentRepository repository = new InMemoryPaymentRepository();
    private final CountingGateway gateway = new CountingGateway();
    private final PaymentService service = new PaymentService(gateway, repository, Clock.fixed(NOW, ZoneOffset.UTC));
    private final UUID cartId = UUID.randomUUID();

    @Test
    void approvedCardPaymentIsRecordedWithLastDigitsOnly() {
        UUID key = UUID.randomUUID();

        PaymentOutcome outcome = service.process(key, card(cartId, "39.90", "4242"));

        Payment payment = outcome.payment();
        assertFalse(outcome.replayed());
        assertEquals(PaymentStatus.APPROVED, payment.status());
        assertEquals(key, payment.idempotencyKey());
        assertEquals(cartId, payment.cartId());
        assertEquals(new BigDecimal("39.90"), payment.amount());
        assertEquals("4242", payment.cardLastDigits());
        assertNull(payment.pixCode());
        assertEquals(NOW, payment.processedAt());
        assertEquals(payment, repository.findByIdempotencyKey(key).orElseThrow());
        assertEquals(1, gateway.charges());
    }

    @Test
    void declinedCardPaymentIsAlsoRecorded() {
        UUID key = UUID.randomUUID();

        Payment payment = service.process(key, card(cartId, "19.90", "0002")).payment();

        assertEquals(PaymentStatus.DECLINED, payment.status());
        assertEquals(PaymentStatus.DECLINED, repository.findByIdempotencyKey(key).orElseThrow().status());
    }

    @Test
    void approvedPixPaymentHasSimulatedCode() {
        Payment payment = service.process(UUID.randomUUID(), pix(cartId)).payment();

        assertEquals(PaymentStatus.APPROVED, payment.status());
        assertNull(payment.cardLastDigits());
        assertTrue(payment.pixCode().matches("PIX-[0-9A-F]{8}"));
    }

    @Test
    void repeatedKeyAfterApprovalReturnsOriginalResultWithoutChargingAgain() {
        UUID key = UUID.randomUUID();
        Payment original = service.process(key, pix(cartId)).payment();

        PaymentOutcome repeated = service.process(key, pix(cartId));

        assertTrue(repeated.replayed());
        assertEquals(original, repeated.payment()); // same paymentId and the same Pix code
        assertEquals(1, gateway.charges());
    }

    @Test
    void repeatedKeyAfterDeclineReturnsOriginalDecline() {
        UUID key = UUID.randomUUID();
        Payment original = service.process(key, card(cartId, "39.90", "0002")).payment();

        PaymentOutcome repeated = service.process(key, card(cartId, "39.90", "0002"));

        assertTrue(repeated.replayed());
        assertEquals(PaymentStatus.DECLINED, repeated.payment().status());
        assertEquals(original.paymentId(), repeated.payment().paymentId());
        assertEquals(1, gateway.charges());
    }

    @Test
    void newKeyAfterDeclineIsANewAttempt() {
        Payment declined = service.process(UUID.randomUUID(), card(cartId, "39.90", "0002")).payment();

        PaymentOutcome retry = service.process(UUID.randomUUID(), card(cartId, "39.90", "4242"));

        assertFalse(retry.replayed());
        assertEquals(PaymentStatus.APPROVED, retry.payment().status());
        assertNotEquals(declined.paymentId(), retry.payment().paymentId());
        assertEquals(2, gateway.charges());
    }

    @Test
    void sameAmountWithDifferentScaleIsTheSameOperation() {
        UUID key = UUID.randomUUID();
        service.process(key, card(cartId, "39.90", "4242"));

        assertTrue(service.process(key, card(cartId, "39.9", "4242")).replayed());
        assertEquals(1, gateway.charges());
    }

    @Test
    void reusedKeyWithDifferentDataIsAConflictAndNeverCharges() {
        UUID key = UUID.randomUUID();
        service.process(key, card(cartId, "39.90", "4242"));

        assertThrows(IdempotencyKeyConflictException.class, () -> service.process(key, card(UUID.randomUUID(), "39.90", "4242")));
        assertThrows(IdempotencyKeyConflictException.class, () -> service.process(key, card(cartId, "19.90", "4242")));
        assertThrows(IdempotencyKeyConflictException.class, () -> service.process(key, card(cartId, "39.90", "1111")));
        assertThrows(IdempotencyKeyConflictException.class, () -> service.process(key, new PaymentCommand(
                cartId, "Cartão de Crédito", PaymentMethodType.CREDIT_CARD, new BigDecimal("39.90"), "USD", "4242")));
        assertThrows(IdempotencyKeyConflictException.class, () -> service.process(key, new PaymentCommand(
                cartId, "Cartão de Débito", PaymentMethodType.DEBIT_CARD, new BigDecimal("39.90"), "BRL", "4242")));
        assertThrows(IdempotencyKeyConflictException.class, () -> service.process(key, pix(cartId)));
        assertEquals(1, gateway.charges());
    }

    @Test
    void attemptStillProcessingIsNotChargedAgain() {
        UUID key = UUID.randomUUID();
        repository.register(new Payment(UUID.randomUUID(), key, cartId, "Pix", PaymentMethodType.PIX,
                new BigDecimal("39.90"), "BRL", PaymentStatus.PROCESSING, null, null, null));

        assertThrows(PaymentInProgressException.class, () -> service.process(key, pix(cartId)));
        assertEquals(0, gateway.charges());
    }

    @Test
    void idempotencyKeyIsRequired() {
        assertThrows(InvalidPaymentRequestException.class, () -> service.process(null, pix(cartId)));
        assertEquals(0, gateway.charges());
    }

    private static PaymentCommand card(UUID cartId, String amount, String lastDigits) {
        return new PaymentCommand(
                cartId, "Cartão de Crédito", PaymentMethodType.CREDIT_CARD, new BigDecimal(amount), "BRL", lastDigits);
    }

    private static PaymentCommand pix(UUID cartId) {
        return new PaymentCommand(cartId, "Pix", PaymentMethodType.PIX, new BigDecimal("39.90"), "BRL", null);
    }

    static final class CountingGateway extends SimulatedPaymentGateway {
        private final AtomicInteger charges = new AtomicInteger();

        @Override
        public GatewayResult charge(PaymentCommand command) {
            charges.incrementAndGet();
            return super.charge(command);
        }

        int charges() {
            return charges.get();
        }
    }

    /** Same contract as the PostgreSQL repository: the key is unique and registration is atomic. */
    static final class InMemoryPaymentRepository implements PaymentRepository {
        private final Map<UUID, Payment> byKey = new ConcurrentHashMap<>();

        @Override
        public boolean register(Payment attempt) {
            return byKey.putIfAbsent(attempt.idempotencyKey(), attempt) == null;
        }

        @Override
        public Optional<Payment> findByIdempotencyKey(UUID idempotencyKey) {
            return Optional.ofNullable(byKey.get(idempotencyKey));
        }

        @Override
        public void complete(Payment completed) {
            byKey.computeIfPresent(completed.idempotencyKey(), (key, current) -> {
                if (current.status().completed()) {
                    throw new IllegalStateException("already completed");
                }
                return completed;
            });
        }
    }
}
