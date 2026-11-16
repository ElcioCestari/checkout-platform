package com.elciocestari.checkoutbff.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elciocestari.checkoutbff.application.command.CardInput;
import com.elciocestari.checkoutbff.application.command.CheckoutCommand;
import com.elciocestari.checkoutbff.application.result.CheckoutResult;
import com.elciocestari.checkoutbff.domain.exceptions.DuplicatePaymentException;
import com.elciocestari.checkoutbff.domain.exceptions.InvalidCardException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentAttemptConflictException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentDeclinedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentMethodNotAvailableException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentNotConfirmedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentServiceUnavailableException;
import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.models.PaymentApprovedEvent;
import com.elciocestari.checkoutbff.domain.models.PaymentCard;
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
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CheckoutServiceTest {
    @Mock
    private CartRepositoryPort cartRepository;
    @Mock
    private PaymentProcessorPort paymentProcessor;
    @Mock
    private EventPublisherPort eventPublisher;

    private static final Instant PROCESSED_AT = Instant.parse("2026-11-12T12:00:00Z");
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-12T12:00:00Z"), ZoneOffset.UTC);
    private CheckoutService service;
    private UUID cartId;
    private Cart cart;
    private final PaymentMethod creditCard = new PaymentMethod("Cartão de Crédito", PaymentMethodType.CREDIT_CARD);
    private final PaymentMethod pix = new PaymentMethod("Pix", PaymentMethodType.PIX);

    private static CardInput card(String number) {
        return new CardInput("Maria Silva", number, "12/30", "123");
    }

    /** Matches the order of this cart, whatever its (random) idempotency key, which must be present. */
    private PaymentOrder order(PaymentMethod method, PaymentCard card) {
        return argThat(order -> order != null
                && order.cartId().equals(cartId)
                && order.paymentMethod().equals(method)
                && order.amount().compareTo(new BigDecimal("39.90")) == 0
                && order.currency().equals("BRL")
                && Objects.equals(order.card(), card)
                && order.idempotencyKey() != null);
    }

    private static PaymentCard sanitized(String lastDigits) {
        return new PaymentCard("Maria Silva", lastDigits, YearMonth.of(2030, 12));
    }

    @BeforeEach
    void setUp() {
        service = new CheckoutService(cartRepository, paymentProcessor, eventPublisher, clock);
        cartId = UUID.randomUUID();
        Product product = new Product("premium", "Plano Premium", "Plano", new BigDecimal("39.90"), "BRL");
        cart = new Cart(cartId, List.of(product), List.of(creditCard, pix),
                CartStatus.PENDING);
        when(cartRepository.findById(cartId)).thenReturn(Optional.of(cart));
    }

    @Test
    void approvesPaymentAndPublishesEvent() {
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(true);
        when(paymentProcessor.processPayment(order(creditCard, sanitized("1234"))))
                .thenReturn(new PaymentResult(true, "1234", PROCESSED_AT));

        var result = service.execute(new CheckoutCommand(cartId, "Cartão de Crédito", card("4111 1111 1111 1234")));

        assertEquals("APROVADO", result.status());
        assertEquals(Instant.parse("2026-11-12T12:00:00Z"), result.paidAt());
        assertEquals(
                new CheckoutResult.Payment("Cartão de Crédito", "1234", new BigDecimal("39.90"), "BRL"),
                result.payment()
        );
        assertEquals(cart.products(), result.products());
        verify(cartRepository).approvePayment(eq(cartId), any());
        verify(eventPublisher).publish(any(PaymentApprovedEvent.class));
        verify(cartRepository, never()).releasePayment(eq(cartId), any());
    }

    @Test
    void releasesCartForRetryWhenPaymentIsDeclined() {
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(true);
        when(paymentProcessor.processPayment(order(creditCard, sanitized("0002"))))
                .thenReturn(new PaymentResult(false, null, PROCESSED_AT));

        assertThrows(
                PaymentDeclinedException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Cartão de Crédito", card("4000000000000002")))
        );

        verify(cartRepository).releasePayment(eq(cartId), any());
        verify(eventPublisher, never()).publish(any(PaymentApprovedEvent.class));
    }

    @Test
    void rejectsPaymentForUnapprovedMethod() {
        assertThrows(
                PaymentMethodNotAvailableException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Cartão de Débito", card("4111111111111234")))
        );

        verify(cartRepository, never()).claimPayment(eq(cartId), any());
    }

    @Test
    void acceptsPaymentMethodNameIgnoringCaseAndSurroundingSpaces() {
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(true);
        when(paymentProcessor.processPayment(order(pix, null)))
                .thenReturn(new PaymentResult(true, "PIX-ABC12345", PROCESSED_AT));

        var result = service.execute(new CheckoutCommand(cartId, "  pix ", null));

        assertEquals("APROVADO", result.status());
        assertEquals("Pix", result.payment().method());
        assertEquals("PIX-ABC12345", result.payment().lastDigits());
    }

    @Test
    void rejectsAlreadyApprovedCart() {
        Cart approvedCart = cart.withPaymentAttempt(CartStatus.APPROVED, UUID.randomUUID());
        when(cartRepository.findById(cartId)).thenReturn(Optional.of(approvedCart));

        assertThrows(
                DuplicatePaymentException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Cartão de Crédito", card("4111 1111 1111 1234")))
        );

        verify(cartRepository, never()).claimPayment(eq(cartId), any());
        verify(paymentProcessor, never()).processPayment(any());
    }

    @Test
    void requiresCardDataForCardMethods() {
        assertThrows(
                InvalidCardException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Cartão de Crédito", null))
        );
        verify(cartRepository, never()).claimPayment(eq(cartId), any());
    }

    @Test
    void rejectsCardDataForPix() {
        assertThrows(
                InvalidCardException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Pix", card("4111111111111111")))
        );
        verify(cartRepository, never()).claimPayment(eq(cartId), any());
    }

    @Test
    void rejectsExpiredCard() {
        var expired = new CardInput("Maria Silva", "4111111111111111", "10/26", "123");

        assertThrows(
                InvalidCardException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Cartão de Crédito", expired))
        );
    }

    @Test
    void rejectsInvalidCvv() {
        var invalid = new CardInput("Maria Silva", "4111111111111111", "12/30", "12");

        assertThrows(
                InvalidCardException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Cartão de Crédito", invalid))
        );
    }

    @Test
    void sendsOnlySanitizedCardDataToPaymentProcessor() {
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(true);
        when(paymentProcessor.processPayment(any()))
                .thenReturn(new PaymentResult(true, "1111", PROCESSED_AT));

        service.execute(new CheckoutCommand(cartId, "Cartão de Crédito", card("4111111111111111")));

        verify(paymentProcessor).processPayment(order(creditCard, sanitized("1111")));
        assertFalse(sanitized("1111").toString().contains("4111111111111111"));
        assertFalse(card("4111111111111111").toString().contains("4111111111111111"));
    }

    @Test
    void releasesCartWhenPaymentServiceCertainlyDidNotProcessThePayment() {
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(true);
        when(paymentProcessor.processPayment(any()))
                .thenThrow(new PaymentServiceUnavailableException(cartId, new RuntimeException("connection refused")));

        assertThrows(
                PaymentServiceUnavailableException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Pix", null))
        );

        verify(cartRepository).releasePayment(eq(cartId), any());
        verify(cartRepository, never()).approvePayment(eq(cartId), any());
    }

    @Test
    void keepsCartInProcessingWhenPaymentOutcomeIsUnknown() {
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(true);
        when(paymentProcessor.processPayment(any()))
                .thenThrow(new PaymentNotConfirmedException(cartId, new RuntimeException("read timed out")));

        assertThrows(
                PaymentNotConfirmedException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Pix", null))
        );

        // the payment may have been charged: releasing the cart could allow a second charge
        verify(cartRepository, never()).releasePayment(eq(cartId), any());
        verify(cartRepository, never()).approvePayment(eq(cartId), any());
    }

    @Test
    void keepsCartInProcessingWhenApprovedPaymentCannotBePersisted() {
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(true);
        when(paymentProcessor.processPayment(any()))
                .thenReturn(new PaymentResult(true, "PIX-ABC12345", PROCESSED_AT));
        doThrow(new RuntimeException("database unavailable")).when(cartRepository).approvePayment(eq(cartId), any());

        assertThrows(
                RuntimeException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Pix", null))
        );

        // ms-payment already charged: releasing the cart would allow a second charge
        verify(cartRepository).approvePayment(eq(cartId), any());
        verify(cartRepository, never()).releasePayment(eq(cartId), any());
        verify(eventPublisher, never()).publish(any(PaymentApprovedEvent.class));
    }

    // --- idempotency key ---

    @Test
    void newAttemptPersistsANewKeyWithTheClaimAndSendsThatKey() {
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(true);
        when(paymentProcessor.processPayment(any())).thenReturn(new PaymentResult(true, "PIX-1", PROCESSED_AT));

        service.execute(new CheckoutCommand(cartId, "Pix", null));

        ArgumentCaptor<UUID> claimedKey = ArgumentCaptor.forClass(UUID.class);
        ArgumentCaptor<PaymentOrder> sent = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(cartRepository).claimPayment(eq(cartId), claimedKey.capture());
        verify(paymentProcessor).processPayment(sent.capture());
        assertNotNull(claimedKey.getValue());
        assertEquals(claimedKey.getValue(), sent.getValue().idempotencyKey());
        verify(cartRepository).approvePayment(cartId, claimedKey.getValue());
    }

    @Test
    void repetitionOfAnAttemptInProgressReusesThePersistedKeyWithoutANewClaim() {
        UUID persistedKey = UUID.randomUUID();
        when(cartRepository.findById(cartId))
                .thenReturn(Optional.of(cart.withPaymentAttempt(CartStatus.PROCESSING, persistedKey)));
        when(paymentProcessor.processPayment(any())).thenReturn(new PaymentResult(true, "PIX-1", PROCESSED_AT));

        var result = service.execute(new CheckoutCommand(cartId, "Pix", null));

        assertEquals("APROVADO", result.status());
        ArgumentCaptor<PaymentOrder> sent = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(paymentProcessor).processPayment(sent.capture());
        assertEquals(persistedKey, sent.getValue().idempotencyKey());
        verify(cartRepository, never()).claimPayment(any(), any());
        verify(cartRepository).approvePayment(cartId, persistedKey);
    }

    @Test
    void repetitionAnsweredAsDeclinedReleasesTheCart() {
        UUID persistedKey = UUID.randomUUID();
        when(cartRepository.findById(cartId))
                .thenReturn(Optional.of(cart.withPaymentAttempt(CartStatus.PROCESSING, persistedKey)));
        when(paymentProcessor.processPayment(any())).thenReturn(new PaymentResult(false, null, PROCESSED_AT));

        assertThrows(
                PaymentDeclinedException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Cartão de Crédito", card("4000000000000002")))
        );

        verify(cartRepository).releasePayment(cartId, persistedKey);
    }

    @Test
    void repetitionThatCannotReachThePaymentServiceKeepsCartProcessing() {
        UUID persistedKey = UUID.randomUUID();
        when(cartRepository.findById(cartId))
                .thenReturn(Optional.of(cart.withPaymentAttempt(CartStatus.PROCESSING, persistedKey)));
        when(paymentProcessor.processPayment(any()))
                .thenThrow(new PaymentServiceUnavailableException(cartId, new RuntimeException("connection refused")));

        // this request was not processed, but the earlier one with the same key may have been charged
        assertThrows(
                PaymentNotConfirmedException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Pix", null))
        );

        verify(cartRepository, never()).releasePayment(any(), any());
    }

    @Test
    void repetitionOfAnUnknownOutcomeKeepsCartProcessing() {
        UUID persistedKey = UUID.randomUUID();
        when(cartRepository.findById(cartId))
                .thenReturn(Optional.of(cart.withPaymentAttempt(CartStatus.PROCESSING, persistedKey)));
        when(paymentProcessor.processPayment(any()))
                .thenThrow(new PaymentNotConfirmedException(cartId, new RuntimeException("read timed out")));

        assertThrows(PaymentNotConfirmedException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));

        verify(cartRepository, never()).releasePayment(any(), any());
    }

    @Test
    void attemptConflictKeepsCartProcessing() {
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(true);
        when(paymentProcessor.processPayment(any())).thenThrow(new PaymentAttemptConflictException(
                cartId, PaymentAttemptConflictException.Reason.IN_PROGRESS, new RuntimeException("409")));

        assertThrows(DuplicatePaymentException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));

        verify(cartRepository, never()).releasePayment(any(), any());
        verify(cartRepository, never()).approvePayment(any(), any());
    }

    @Test
    void cartProcessingWithoutKeyIsStillRejectedAsDuplicate() {
        // carts claimed before the key existed (or a concurrent claim in between): no attempt to repeat
        when(cartRepository.findById(cartId)).thenReturn(Optional.of(cart.withStatus(CartStatus.PROCESSING)));
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(false);

        assertThrows(DuplicatePaymentException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));

        verify(paymentProcessor, never()).processPayment(any());
    }

    // --- safe by default: the cart is released only when nothing was certainly charged ---

    @Test
    void noResultFromPaymentProcessorKeepsCartProcessing() {
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(true);
        when(paymentProcessor.processPayment(any())).thenReturn(null);

        assertThrows(PaymentNotConfirmedException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));

        verify(cartRepository, never()).releasePayment(any(), any());
        verify(cartRepository, never()).approvePayment(any(), any());
    }

    @Test
    void unexpectedErrorAfterCallingThePaymentServiceKeepsCartProcessing() {
        when(cartRepository.claimPayment(eq(cartId), any())).thenReturn(true);
        when(paymentProcessor.processPayment(any())).thenThrow(new IllegalStateException("unexpected"));

        assertThrows(IllegalStateException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));

        // the request may have reached ms-payment: only a certain "not charged" releases the cart
        verify(cartRepository, never()).releasePayment(any(), any());
    }

    @Test
    void failureBeforeReservingTheCartDoesNotTouchIt() {
        Cart emptyCart = new Cart(cartId, List.of(), List.of(pix), CartStatus.PENDING);
        when(cartRepository.findById(cartId)).thenReturn(Optional.of(emptyCart));

        assertThrows(RuntimeException.class, () -> service.execute(new CheckoutCommand(cartId, "Pix", null)));

        verify(cartRepository, never()).claimPayment(any(), any());
        verify(cartRepository, never()).releasePayment(any(), any());
        verify(paymentProcessor, never()).processPayment(any());
    }
}
