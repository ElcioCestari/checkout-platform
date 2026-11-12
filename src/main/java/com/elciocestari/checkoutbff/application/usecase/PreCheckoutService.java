package com.elciocestari.checkoutbff.application.usecase;

import com.elciocestari.checkoutbff.domain.exceptions.InvalidCheckoutException;
import com.elciocestari.checkoutbff.domain.exceptions.ProductNotFoundException;
import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.models.Product;
import com.elciocestari.checkoutbff.domain.ports.inbound.PreCheckoutUseCase;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentGatewayPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.ProductCatalogPort;
import java.util.List;
import java.util.UUID;

public class PreCheckoutService implements PreCheckoutUseCase {
    private final ProductCatalogPort productCatalog;
    private final PaymentGatewayPort paymentGateway;
    private final CartRepositoryPort cartRepository;

    public PreCheckoutService(
            ProductCatalogPort productCatalog,
            PaymentGatewayPort paymentGateway,
            CartRepositoryPort cartRepository
    ) {
        this.productCatalog = productCatalog;
        this.paymentGateway = paymentGateway;
        this.cartRepository = cartRepository;
    }

    @Override
    public Cart execute(List<String> productSlugs) {
        if (productSlugs == null || productSlugs.isEmpty()
                || productSlugs.stream().anyMatch(slug -> slug == null || slug.isBlank())) {
            throw new InvalidCheckoutException("At least one valid product slug is required");
        }

        List<Product> products = productSlugs.stream()
                .map(slug -> productCatalog.findBySlug(slug)
                        .orElseThrow(() -> new ProductNotFoundException(slug)))
                .toList();
        var paymentMethods = paymentGateway.getAvailablePaymentMethods();
        if (paymentMethods == null || paymentMethods.isEmpty()) {
            throw new InvalidCheckoutException("No payment methods are currently available");
        }

        Cart cart = new Cart(UUID.randomUUID(), products, paymentMethods, CartStatus.PENDING);
        cartRepository.save(cart);
        return cart;
    }
}
