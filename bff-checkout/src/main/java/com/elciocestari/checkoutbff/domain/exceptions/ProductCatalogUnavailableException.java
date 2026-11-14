package com.elciocestari.checkoutbff.domain.exceptions;

/**
 * The product catalog could not be queried (timeout, connection failure, unexpected response).
 * Distinct from {@link ProductNotFoundException}, which means the catalog answered and the product does not exist.
 */
public class ProductCatalogUnavailableException extends RuntimeException {
    public ProductCatalogUnavailableException(String slug, Throwable cause) {
        super("Product catalog unavailable while fetching product: " + slug, cause);
    }
}
