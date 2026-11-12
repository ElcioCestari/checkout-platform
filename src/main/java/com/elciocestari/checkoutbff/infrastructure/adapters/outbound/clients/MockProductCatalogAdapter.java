package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients;

import com.elciocestari.checkoutbff.domain.models.Product;
import com.elciocestari.checkoutbff.domain.ports.outbound.ProductCatalogPort;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class MockProductCatalogAdapter implements ProductCatalogPort {
    private final Map<String, Product> products = Map.of(
            "premium", new Product(
                    "premium",
                    "Plano Premium",
                    "Assinatura mensal com catálogo completo",
                    new BigDecimal("39.90"),
                    "BRL"
            )
    );

    @Override
    public Optional<Product> findBySlug(String slug) {
        return Optional.ofNullable(products.get(slug));
    }
}
