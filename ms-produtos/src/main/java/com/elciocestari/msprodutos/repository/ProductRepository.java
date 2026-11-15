package com.elciocestari.msprodutos.repository;

import com.elciocestari.msprodutos.entity.Product;
import java.util.Optional;

/**
 * Acesso aos dados do catálogo. Implementado em PostgreSQL por {@link JpaProductRepository}.
 */
public interface ProductRepository {
    Optional<Product> findBySlug(String slug);
}
