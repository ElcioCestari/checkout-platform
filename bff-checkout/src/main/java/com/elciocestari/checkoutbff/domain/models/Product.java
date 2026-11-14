package com.elciocestari.checkoutbff.domain.models;

import java.math.BigDecimal;

public record Product(String slug, String name, String description, BigDecimal price, String currency) {
}
