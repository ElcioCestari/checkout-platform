package com.elciocestari.msprodutos.repository;

import com.elciocestari.msprodutos.entity.Product;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/**
 * Mapping of the {@code product} table. Persistence detail only: the rest of the service works with the
 * {@link Product} record, which keeps validating the product invariants when a row is read.
 */
@Entity
@Table(name = "product")
class ProductJpaEntity {
    @Id
    private String slug;

    @Column(nullable = false)
    private String name;

    private String description;

    @Column(nullable = false)
    private BigDecimal price;

    @Column(nullable = false)
    private String currency;

    protected ProductJpaEntity() {
        // required by JPA
    }

    Product toDomain() {
        return new Product(slug, name, description, price, currency);
    }
}
