package com.elciocestari.checkoutbff.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elciocestari.checkoutbff.domain.exceptions.DuplicatePaymentException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentDeclinedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentMethodNotAvailableException;
import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.models.CheckoutCommand;
import com.elciocestari.checkoutbff.domain.models.PaymentApprovedEvent;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentMethodType;
import com.elciocestari.checkoutbff.domain.models.PaymentResult;
import com.elciocestari.checkoutbff.domain.models.Product;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.EventPublisherPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentGatewayPort;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CheckoutServiceTest {
    @Mock
    private CartRepositoryPort cartRepository;
    @Mock
    private PaymentGatewayPort paymentGateway;
    @Mock
    private EventPublisherPort eventPublisher;

    private CheckoutService service;
    private UUID cartId;
    private Cart cart;
    private final PaymentMethod creditCard = new PaymentMethod("Cartão de Crédito", PaymentMethodType.CREDIT_CARD);
    private final PaymentMethod pix = new PaymentMethod("Pix", PaymentMethodType.PIX);

    @BeforeEach
    void setUp() {
        service = new CheckoutService(cartRepository, paymentGateway, eventPublisher);
        cartId = UUID.randomUUID();
        Product product = new Product("premium", "Plano Premium", "Plano", new BigDecimal("39.90"), "BRL");
        cart = new Cart(cartId, List.of(product), List.of(creditCard, pix),
                CartStatus.PENDING);
        when(cartRepository.findById(cartId)).thenReturn(Optional.of(cart));
    }

    @Test
    void approvesPaymentAndPublishesEvent() {
        when(cartRepository.claimPayment(cartId)).thenReturn(true);
        when(paymentGateway.processPayment(creditCard, new BigDecimal("39.90"), "1234"))
                .thenReturn(new PaymentResult(true, "1234", null));

        var result = service.execute(new CheckoutCommand(cartId, "Cartão de Crédito", "1234"));

        assertEquals("APROVADO", result.status());
        assertEquals("1234", result.lastDigits());
        verify(cartRepository).approvePayment(cartId);
        verify(eventPublisher).publish(any(PaymentApprovedEvent.class));
        verify(cartRepository, never()).releasePayment(cartId);
    }

    @Test
    void releasesCartForRetryWhenPaymentIsDeclined() {
        when(cartRepository.claimPayment(cartId)).thenReturn(true);
        when(paymentGateway.processPayment(creditCard, new BigDecimal("39.90"), "0002"))
                .thenReturn(new PaymentResult(false, null, null));

        assertThrows(
                PaymentDeclinedException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Cartão de Crédito", "0002"))
        );

        verify(cartRepository).releasePayment(cartId);
        verify(eventPublisher, never()).publish(any(PaymentApprovedEvent.class));
    }

    @Test
    void rejectsPaymentForUnapprovedMethod() {
        assertThrows(
                PaymentMethodNotAvailableException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Cartão de Débito", "1234"))
        );

        verify(cartRepository, never()).claimPayment(cartId);
    }

    @Test
    void acceptsPaymentMethodNameIgnoringCaseAndSurroundingSpaces() {
        when(cartRepository.claimPayment(cartId)).thenReturn(true);
        when(paymentGateway.processPayment(pix, new BigDecimal("39.90"), null))
                .thenReturn(new PaymentResult(true, null, "pix-code"));

        var result = service.execute(new CheckoutCommand(cartId, "  pix ", null));

        assertEquals("APROVADO", result.status());
    }

    @Test
    void rejectsAlreadyApprovedCart() {
        Cart approvedCart = cart.withStatus(CartStatus.APPROVED);
        when(cartRepository.findById(cartId)).thenReturn(Optional.of(approvedCart));

        assertThrows(
                DuplicatePaymentException.class,
                () -> service.execute(new CheckoutCommand(cartId, "Cartão de Crédito", "1234"))
        );

        verify(cartRepository, never()).claimPayment(cartId);
    }
}
