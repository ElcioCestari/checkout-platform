package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msprodutos;

import com.elciocestari.checkoutbff.domain.exceptions.ProductCatalogUnavailableException;
import com.elciocestari.checkoutbff.domain.models.Product;
import com.elciocestari.checkoutbff.domain.ports.outbound.ProductCatalogPort;
import java.util.Optional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Outbound adapter that fetches products from ms-produtos over HTTP.
 * <p>
 * A 404 means "product does not exist" and becomes an empty result; any other failure
 * (connection, timeout, 5xx, invalid body) means the catalog is unavailable.
 */
public class MsProdutosProductCatalogAdapter implements ProductCatalogPort {
    private final RestClient restClient;

    public MsProdutosProductCatalogAdapter(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public Optional<Product> findBySlug(String slug) {
        try {
            MsProdutosProductResponse response = restClient.get()
                    .uri("/products/{slug}", slug)
                    .retrieve()
                    .body(MsProdutosProductResponse.class);
            return Optional.of(toDomain(slug, response));
        } catch (HttpClientErrorException.NotFound notFound) {
            return Optional.empty();
        } catch (RestClientException exception) {
            throw new ProductCatalogUnavailableException(slug, exception);
        }
    }

    private static Product toDomain(String slug, MsProdutosProductResponse response) {
        // Product invariants are enforced by ms-produtos; here we only guard against an empty body.
        if (response == null) {
            throw new ProductCatalogUnavailableException(
                    slug, new IllegalStateException("Empty product payload from ms-produtos")
            );
        }
        return new Product(
                response.slug(), response.name(), response.description(), response.price(), response.currency()
        );
    }
}
