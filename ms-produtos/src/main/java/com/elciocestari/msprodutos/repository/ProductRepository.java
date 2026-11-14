package com.elciocestari.msprodutos.repository;

import com.elciocestari.msprodutos.entity.Product;
import java.util.Optional;

/**
 * Acesso aos dados do catálogo. Hoje em memória; é o ponto de troca para PostgreSQL.
 */
public interface ProductRepository {
    Optional<Product> findBySlug(String slug);
}
