package com.elciocestari.msprodutos.dto;

import com.elciocestari.msprodutos.entity.Product;
import java.math.BigDecimal;

public record ProductResponse(String slug, String name, String description, BigDecimal price, String currency) {
    public static ProductResponse from(Product product) {
        return new ProductResponse(
                product.slug(), product.name(), product.description(), product.price(), product.currency()
        );
    }
}
