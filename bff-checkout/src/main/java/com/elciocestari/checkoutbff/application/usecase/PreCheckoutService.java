package com.elciocestari.checkoutbff.application.usecase;

import com.elciocestari.checkoutbff.application.command.PreCheckoutCommand;
import com.elciocestari.checkoutbff.application.ports.inbound.PreCheckoutUseCase;
import com.elciocestari.checkoutbff.application.result.PreCheckoutResult;
import com.elciocestari.checkoutbff.domain.exceptions.InvalidCheckoutException;
import com.elciocestari.checkoutbff.domain.exceptions.ProductNotFoundException;
import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.models.Product;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentMethodsPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.ProductCatalogPort;
import java.util.List;
import java.util.UUID;

public class PreCheckoutService implements PreCheckoutUseCase {
    private final ProductCatalogPort productCatalog;
    private final PaymentMethodsPort paymentMethodsPort;
    private final CartRepositoryPort cartRepository;

    public PreCheckoutService(
            ProductCatalogPort productCatalog,
            PaymentMethodsPort paymentMethodsPort,
            CartRepositoryPort cartRepository
    ) {
        this.productCatalog = productCatalog;
        this.paymentMethodsPort = paymentMethodsPort;
        this.cartRepository = cartRepository;
    }

    @Override
    public PreCheckoutResult execute(PreCheckoutCommand command) {
        List<String> productSlugs = command == null ? null : command.productSlugs();
        if (productSlugs == null || productSlugs.isEmpty()
                || productSlugs.stream().anyMatch(slug -> slug == null || slug.isBlank())) {
            throw new InvalidCheckoutException("At least one valid product slug is required");
        }

        List<Product> products = productSlugs.stream()
                .map(slug -> productCatalog.findBySlug(slug)
                        .orElseThrow(() -> new ProductNotFoundException(slug)))
                .toList();
        var paymentMethods = paymentMethodsPort.findAvailable();
        if (paymentMethods == null || paymentMethods.isEmpty()) {
            throw new InvalidCheckoutException("No payment methods are currently available");
        }

        Cart cart = new Cart(UUID.randomUUID(), products, paymentMethods, CartStatus.PENDING);
        cartRepository.save(cart);
        return new PreCheckoutResult(cart.cartId(), cart.products(), cart.paymentMethods());
    }
}
