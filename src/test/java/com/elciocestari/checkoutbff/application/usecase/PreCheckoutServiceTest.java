package com.elciocestari.checkoutbff.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elciocestari.checkoutbff.domain.exceptions.ProductNotFoundException;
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

        var cart = service.execute(List.of("premium"));

        assertEquals(CartStatus.PENDING, cart.status());
        assertEquals(List.of(premium), cart.products());
        assertEquals(List.of(pix), cart.paymentMethods());
        verify(cartRepository).save(cart);
    }

    @Test
    void failsWhenProductDoesNotExist() {
        when(productCatalog.findBySlug("missing")).thenReturn(Optional.empty());

        assertThrows(ProductNotFoundException.class, () -> service.execute(List.of("missing")));
    }
}
