package com.elciocestari.msprodutos.exception;

public class ProductNotFoundException extends RuntimeException {
    private final String slug;

    public ProductNotFoundException(String slug) {
        super("Product not found: " + slug);
        this.slug = slug;
    }

    public String slug() {
        return slug;
    }
}
