package com.elciocestari.msprodutos.entity;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class ProductTest {
    private static final BigDecimal PRICE = new BigDecimal("39.90");

    @Test
    void createsValidProduct() {
        assertDoesNotThrow(() -> new Product("premium", "Plano Premium", "Descrição", PRICE, "BRL"));
    }

    @Test
    void allowsMissingDescription() {
        assertDoesNotThrow(() -> new Product("premium", "Plano Premium", null, PRICE, "BRL"));
    }

    @Test
    void rejectsMissingSlug() {
        assertThrows(IllegalArgumentException.class, () -> new Product(null, "Plano Premium", null, PRICE, "BRL"));
        assertThrows(IllegalArgumentException.class, () -> new Product(" ", "Plano Premium", null, PRICE, "BRL"));
    }

    @Test
    void rejectsMissingName() {
        assertThrows(IllegalArgumentException.class, () -> new Product("premium", null, null, PRICE, "BRL"));
        assertThrows(IllegalArgumentException.class, () -> new Product("premium", "", null, PRICE, "BRL"));
    }

    @Test
    void rejectsMissingPrice() {
        assertThrows(IllegalArgumentException.class, () -> new Product("premium", "Plano Premium", null, null, "BRL"));
    }

    @Test
    void rejectsZeroOrNegativePrice() {
        assertThrows(IllegalArgumentException.class,
                () -> new Product("premium", "Plano Premium", null, BigDecimal.ZERO, "BRL"));
        assertThrows(IllegalArgumentException.class,
                () -> new Product("premium", "Plano Premium", null, new BigDecimal("-1.00"), "BRL"));
    }

    @Test
    void rejectsMissingCurrency() {
        assertThrows(IllegalArgumentException.class, () -> new Product("premium", "Plano Premium", null, PRICE, null));
    }

    @Test
    void rejectsInvalidCurrency() {
        assertThrows(IllegalArgumentException.class, () -> new Product("premium", "Plano Premium", null, PRICE, "XYZ"));
    }
}
