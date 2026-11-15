package com.elciocestari.msprodutos.repository;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository of the {@code product} table, keyed by slug.
 */
interface ProductJpaRepository extends JpaRepository<ProductJpaEntity, String> {
}
