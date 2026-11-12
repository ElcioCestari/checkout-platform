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
            "basico", new Product(
                    "basico",
                    "Plano Básico",
                    "Assinatura mensal com catálogo essencial",
                    new BigDecimal("19.90"),
                    "BRL"
            ),
            "premium", new Product(
                    "premium",
                    "Plano Premium",
                    "Assinatura mensal com catálogo completo",
                    new BigDecimal("39.90"),
                    "BRL"
            ),
            "familia", new Product(
                    "familia",
                    "Plano Família",
                    "Assinatura mensal com catálogo completo para até 4 perfis",
                    new BigDecimal("59.90"),
                    "BRL"
            )
    );

    @Override
    public Optional<Product> findBySlug(String slug) {
        return Optional.ofNullable(products.get(slug));
    }
}
