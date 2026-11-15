package com.elciocestari.checkoutbff.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.elciocestari.checkoutbff.application.command.PreCheckoutCommand;
import com.elciocestari.checkoutbff.domain.exceptions.InvalidCheckoutException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentMethodsUnavailableException;
import com.elciocestari.checkoutbff.domain.exceptions.ProductNotFoundException;
import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentMethodType;
import com.elciocestari.checkoutbff.domain.models.Product;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentMethodsPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.ProductCatalogPort;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PreCheckoutServiceTest {
    @Mock
    private ProductCatalogPort productCatalog;
    @Mock
    private PaymentMethodsPort paymentMethodsPort;
    @Mock
    private CartRepositoryPort cartRepository;

    private PreCheckoutService service;

    @BeforeEach
    void setUp() {
        service = new PreCheckoutService(productCatalog, paymentMethodsPort, cartRepository);
    }

    @Test
    void createsAndPersistsCartWithCatalogProductsAndPaymentMethods() {
        Product premium = new Product(
                "premium", "Plano Premium", "Assinatura mensal com catálogo completo",
                new BigDecimal("39.90"), "BRL"
        );
        when(productCatalog.findBySlug("premium")).thenReturn(Optional.of(premium));
        PaymentMethod pix = new PaymentMethod("Pix", PaymentMethodType.PIX);
        when(paymentMethodsPort.findAvailable()).thenReturn(List.of(pix));

        var result = service.execute(new PreCheckoutCommand(List.of("premium")));

        ArgumentCaptor<Cart> savedCart = ArgumentCaptor.forClass(Cart.class);
        verify(cartRepository).save(savedCart.capture());
        assertEquals(CartStatus.PENDING, savedCart.getValue().status());
        assertEquals(savedCart.getValue().cartId(), result.cartId());
        assertEquals(List.of(premium), result.products());
        assertEquals(List.of(pix), result.paymentMethods());
    }

    @Test
    void doesNotCreateCartWhenPaymentMethodsAreUnavailable() {
        Product premium = new Product(
                "premium", "Plano Premium", "Assinatura mensal com catálogo completo",
                new BigDecimal("39.90"), "BRL"
        );
        when(productCatalog.findBySlug("premium")).thenReturn(Optional.of(premium));
        when(paymentMethodsPort.findAvailable())
                .thenThrow(new PaymentMethodsUnavailableException(new RuntimeException("down")));

        assertThrows(PaymentMethodsUnavailableException.class,
                () -> service.execute(new PreCheckoutCommand(List.of("premium"))));
        verifyNoInteractions(cartRepository);
    }

    @Test
    void failsWhenNoPaymentMethodIsAvailable() {
        Product premium = new Product(
                "premium", "Plano Premium", "Assinatura mensal com catálogo completo",
                new BigDecimal("39.90"), "BRL"
        );
        when(productCatalog.findBySlug("premium")).thenReturn(Optional.of(premium));
        when(paymentMethodsPort.findAvailable()).thenReturn(List.of());

        assertThrows(InvalidCheckoutException.class,
                () -> service.execute(new PreCheckoutCommand(List.of("premium"))));
        verifyNoInteractions(cartRepository);
    }

    @Test
    void failsWhenProductDoesNotExist() {
        when(productCatalog.findBySlug("missing")).thenReturn(Optional.empty());

        assertThrows(ProductNotFoundException.class, () -> service.execute(new PreCheckoutCommand(List.of("missing"))));
    }
}
