package com.elciocestari.checkoutbff.domain.exceptions;

public class ProductNotFoundException extends RuntimeException {
    public ProductNotFoundException(String slug) {
        super("Product not found: " + slug);
    }
}
