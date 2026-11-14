package com.elciocestari.msprodutos.entity;

import java.math.BigDecimal;

/**
 * Representação interna de um produto do catálogo.
 * Não é exposta diretamente na API: o contrato HTTP é {@code ProductResponse}.
 */
public record Product(String slug, String name, String description, BigDecimal price, String currency) {
}
