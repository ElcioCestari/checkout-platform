package com.elciocestari.msprodutos.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.elciocestari.msprodutos.entity.Product;
import com.elciocestari.msprodutos.exception.ProductNotFoundException;
import com.elciocestari.msprodutos.repository.InMemoryProductRepository;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class ProductServiceTest {
    private final ProductService service = new ProductService(new InMemoryProductRepository());

    @Test
    void returnsProductWhenSlugExists() {
        Product product = service.findBySlug("premium");

        assertEquals("premium", product.slug());
        assertEquals("Plano Premium", product.name());
        assertEquals(new BigDecimal("39.90"), product.price());
        assertEquals("BRL", product.currency());
    }

    @Test
    void throwsWhenSlugDoesNotExist() {
        var exception = assertThrows(ProductNotFoundException.class, () -> service.findBySlug("ultra"));

        assertEquals("ultra", exception.slug());
    }
}
