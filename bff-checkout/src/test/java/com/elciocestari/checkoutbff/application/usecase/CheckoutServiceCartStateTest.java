package com.elciocestari.checkoutbff.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elciocestari.checkoutbff.application.command.CheckoutCommand;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentDeclinedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentNotConfirmedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentServiceUnavailableException;
import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentMethodType;
import com.elciocestari.checkoutbff.domain.models.PaymentOrder;
import com.elciocestari.checkoutbff.domain.models.PaymentResult;
import com.elciocestari.checkoutbff.domain.models.Product;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.EventPublisherPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentProcessorPort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Checks the cart status left behind by each checkout outcome, using an in-memory cart repository that follows
 * the same status transitions as {@code JpaCartRepository}.
 */
@ExtendWith(MockitoExtension.class)
class CheckoutServiceCartStateTest {
    private static final Instant PROCESSED_AT = Instant.parse("2026-11-12T12:00:00Z");

    @Mock
    private PaymentProcessorPort paymentProcessor;
    @Mock
    private EventPublisherPort eventPublisher;

    private InMemoryCartRepository cartRepository;
    private CheckoutService service;
    private UUID cartId;

    @BeforeEach
    void setUp() {
        cartRepository = spy(new InMemoryCartRepository());
        Clock clock = Clock.fixed(PROCESSED_AT, ZoneOffset.UTC);
        service = new CheckoutService(cartRepository, paymentProcessor, eventPublisher, clock);
        cartId = UUID.randomUUID();
        Product product = new Product("premium", "Plano Premium", "Plano", new BigDecimal("39.90"), "BRL");
        cartRepository.save(new Cart(cartId, List.of(product),
                List.of(new PaymentMethod("Pix", PaymentMethodType.PIX)), CartStatus.PENDING));
    }

    @Test
    void cartEndsApprovedWhenPaymentIsApprovedAndPersisted() {
        when(paymentProcessor.processPayment(any())).thenReturn(new PaymentResult(true, "PIX-1", PROCESSED_AT));

        service.execute(new CheckoutCommand(cartId, "Pix", null));

        assertEquals(CartStatus.APPROVED, cartRepository.status(cartId));
        verify(cartRepository, never()).releasePayment(eq(cartId), any());
    }

    @Test
    void cartReturnsToPendingWhenPaymentIsDeclined() {
        when(paymentProcessor.processPayment(any())).thenReturn(new PaymentResult(false, null, PROCESSED_AT));

        assertThrows(PaymentDeclinedException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));

        assertEquals(CartStatus.PENDING, cartRepository.status(cartId));
    }

    @Test
    void cartReturnsToPendingWhenPaymentServiceCertainlyDidNotProcessThePayment() {
        when(paymentProcessor.processPayment(any()))
                .thenThrow(new PaymentServiceUnavailableException(cartId, new RuntimeException("connection refused")));

        assertThrows(
                PaymentServiceUnavailableException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Pix", null))
        );

        assertEquals(CartStatus.PENDING, cartRepository.status(cartId));
        verify(cartRepository).releasePayment(eq(cartId), any());
    }

    @Test
    void cartStaysProcessingWhenApprovedPaymentCannotBePersisted() {
        when(paymentProcessor.processPayment(any())).thenReturn(new PaymentResult(true, "PIX-1", PROCESSED_AT));
        cartRepository.failOnApprove = true;

        assertThrows(IllegalStateException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));

        assertEquals(CartStatus.PROCESSING, cartRepository.status(cartId));
        verify(cartRepository, never()).releasePayment(eq(cartId), any());
    }

    @Test
    void newLegitimateAttemptAfterDeclineGetsANewKey() {
        when(paymentProcessor.processPayment(any()))
                .thenReturn(new PaymentResult(false, null, PROCESSED_AT))
                .thenReturn(new PaymentResult(true, "PIX-1", PROCESSED_AT));

        assertThrows(PaymentDeclinedException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));
        assertEquals(CartStatus.PENDING, cartRepository.status(cartId));
        assertNull(cartRepository.findById(cartId).orElseThrow().paymentAttemptKey());

        service.execute(new CheckoutCommand(cartId, "Pix", null));

        ArgumentCaptor<PaymentOrder> sent = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(paymentProcessor, times(2)).processPayment(sent.capture());
        UUID declinedKey = sent.getAllValues().get(0).idempotencyKey();
        UUID approvedKey = sent.getAllValues().get(1).idempotencyKey();
        assertNotEquals(declinedKey, approvedKey);
        assertEquals(CartStatus.APPROVED, cartRepository.status(cartId));
        assertEquals(approvedKey, cartRepository.findById(cartId).orElseThrow().paymentAttemptKey());
    }

    @Test
    void unknownOutcomeKeepsTheKeySoTheRepetitionReusesIt() {
        when(paymentProcessor.processPayment(any()))
                .thenThrow(new PaymentNotConfirmedException(cartId, new RuntimeException("read timed out")))
                .thenReturn(new PaymentResult(true, "PIX-1", PROCESSED_AT));

        assertThrows(PaymentNotConfirmedException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));
        assertEquals(CartStatus.PROCESSING, cartRepository.status(cartId));
        UUID persistedKey = cartRepository.findById(cartId).orElseThrow().paymentAttemptKey();
        assertNotNull(persistedKey);

        service.execute(new CheckoutCommand(cartId, "Pix", null));

        ArgumentCaptor<PaymentOrder> sent = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(paymentProcessor, times(2)).processPayment(sent.capture());
        assertEquals(persistedKey, sent.getAllValues().get(0).idempotencyKey());
        assertEquals(persistedKey, sent.getAllValues().get(1).idempotencyKey());
        assertEquals(CartStatus.APPROVED, cartRepository.status(cartId));
    }

    @Test
    void approvalNotRecordedIsCompletedByRepeatingTheSameAttempt() {
        // P1 scenario followed by a repetition: ms-payment answers the same key with the original approval
        when(paymentProcessor.processPayment(any())).thenReturn(new PaymentResult(true, "PIX-1", PROCESSED_AT));
        cartRepository.failOnApprove = true;
        assertThrows(IllegalStateException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));
        assertEquals(CartStatus.PROCESSING, cartRepository.status(cartId));

        cartRepository.failOnApprove = false;
        service.execute(new CheckoutCommand(cartId, "Pix", null));

        ArgumentCaptor<PaymentOrder> sent = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(paymentProcessor, times(2)).processPayment(sent.capture());
        assertEquals(sent.getAllValues().get(0).idempotencyKey(), sent.getAllValues().get(1).idempotencyKey());
        assertEquals(CartStatus.APPROVED, cartRepository.status(cartId));
        verify(cartRepository, never()).releasePayment(eq(cartId), any());
    }

    @Test
    void cartStaysProcessingWhenPaymentProcessorReturnsNoResult() {
        when(paymentProcessor.processPayment(any())).thenReturn(null);

        assertThrows(PaymentNotConfirmedException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));

        assertEquals(CartStatus.PROCESSING, cartRepository.status(cartId));
        assertNotNull(cartRepository.findById(cartId).orElseThrow().paymentAttemptKey());
        verify(cartRepository, never()).releasePayment(eq(cartId), any());
    }

    static class InMemoryCartRepository implements CartRepositoryPort {
        private final Map<UUID, Cart> carts = new HashMap<>();
        boolean failOnApprove;

        @Override
        public void save(Cart cart) {
            carts.put(cart.cartId(), cart);
        }

        @Override
        public Optional<Cart> findById(UUID cartId) {
            return Optional.ofNullable(carts.get(cartId));
        }

        @Override
        public boolean claimPayment(UUID cartId, UUID attemptKey) {
            Cart cart = carts.get(cartId);
            if (cart == null || cart.status() != CartStatus.PENDING) {
                return false;
            }
            carts.put(cartId, cart.withPaymentAttempt(CartStatus.PROCESSING, attemptKey));
            return true;
        }

        @Override
        public void approvePayment(UUID cartId, UUID attemptKey) {
            if (failOnApprove) {
                throw new IllegalStateException("database unavailable");
            }
            Cart cart = carts.get(cartId);
            if (cart == null || cart.status() != CartStatus.PROCESSING || !attemptKey.equals(cart.paymentAttemptKey())) {
                throw new IllegalStateException("Invalid cart status transition");
            }
            carts.put(cartId, cart.withStatus(CartStatus.APPROVED));
        }

        @Override
        public boolean releasePayment(UUID cartId, UUID attemptKey) {
            Cart cart = carts.get(cartId);
            if (cart == null || cart.status() != CartStatus.PROCESSING || !attemptKey.equals(cart.paymentAttemptKey())) {
                return false;
            }
            carts.put(cartId, cart.withPaymentAttempt(CartStatus.PENDING, null));
            return true;
        }

        CartStatus status(UUID cartId) {
            return carts.get(cartId).status();
        }
    }
}
