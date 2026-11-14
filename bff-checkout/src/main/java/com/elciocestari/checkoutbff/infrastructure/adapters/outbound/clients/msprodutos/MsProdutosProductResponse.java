package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msprodutos;

import java.math.BigDecimal;

/**
 * HTTP contract of {@code GET /products/{slug}} in ms-produtos. Owned by the BFF; never shared with the service.
 */
public record MsProdutosProductResponse(
        String slug,
        String name,
        String description,
        BigDecimal price,
        String currency
) {
}
