package com.elciocestari.msprodutos.service;

import com.elciocestari.msprodutos.entity.Product;
import com.elciocestari.msprodutos.exception.ProductNotFoundException;
import com.elciocestari.msprodutos.repository.ProductRepository;
import org.springframework.stereotype.Service;

@Service
public class ProductService {
    private final ProductRepository productRepository;

    public ProductService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    public Product findBySlug(String slug) {
        return productRepository.findBySlug(slug)
                .orElseThrow(() -> new ProductNotFoundException(slug));
    }
}
