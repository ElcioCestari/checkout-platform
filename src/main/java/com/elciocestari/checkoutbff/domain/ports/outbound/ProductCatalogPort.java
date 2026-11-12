package com.elciocestari.checkoutbff.domain.ports.outbound;

import com.elciocestari.checkoutbff.domain.models.Product;
import java.util.Optional;

public interface ProductCatalogPort {
    Optional<Product> findBySlug(String slug);
}
