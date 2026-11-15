package com.elciocestari.msprodutos.repository;

import com.elciocestari.msprodutos.entity.Product;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/**
 * Catalog stored in PostgreSQL. The products are created by the Flyway migrations in {@code db/migration}.
 */
@Repository
public class JpaProductRepository implements ProductRepository {
    private final ProductJpaRepository jpaRepository;

    JpaProductRepository(ProductJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public Optional<Product> findBySlug(String slug) {
        return jpaRepository.findById(slug).map(ProductJpaEntity::toDomain);
    }
}
