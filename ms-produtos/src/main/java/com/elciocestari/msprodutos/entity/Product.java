package com.elciocestari.msprodutos.entity;

import java.math.BigDecimal;
import java.util.Currency;

/**
 * Representação interna de um produto do catálogo.
 * Não é exposta diretamente na API: o contrato HTTP é {@code ProductResponse}.
 * <p>
 * Garante as invariantes do produto: slug, nome, preço e moeda são obrigatórios,
 * o preço deve ser maior que zero e a moeda deve ser um código ISO 4217 válido.
 * A descrição é opcional.
 */
public record Product(String slug, String name, String description, BigDecimal price, String currency) {
    public Product {
        requireNotBlank(slug, "slug");
        requireNotBlank(name, "name");
        if (price == null) {
            throw new IllegalArgumentException("price is required");
        }
        if (price.signum() <= 0) {
            throw new IllegalArgumentException("price must be greater than zero");
        }
        requireNotBlank(currency, "currency");
        try {
            Currency.getInstance(currency);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("currency must be a valid ISO 4217 code: " + currency, exception);
        }
    }

    private static void requireNotBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }
}
