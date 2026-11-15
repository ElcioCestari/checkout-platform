package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msprodutos;

import com.elciocestari.checkoutbff.domain.exceptions.ProductCatalogUnavailableException;
import com.elciocestari.checkoutbff.domain.models.Product;
import com.elciocestari.checkoutbff.domain.ports.outbound.ProductCatalogPort;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import java.util.Optional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Outbound adapter that fetches products from ms-produtos over HTTP, protected by the
 * {@code ms-produtos} circuit breaker (configured in {@code application.yaml}).
 * <p>
 * A 404 means "product does not exist" and becomes an empty result; it is a successful call for the
 * circuit breaker. Any other failure (connection, timeout, 5xx, empty body) means the catalog is
 * unavailable and counts as a failure.
 */
public class MsProdutosProductCatalogAdapter implements ProductCatalogPort {
    private final RestClient restClient;

    public MsProdutosProductCatalogAdapter(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    @CircuitBreaker(name = "ms-produtos", fallbackMethod = "circuitOpen")
    public Optional<Product> findBySlug(String slug) {
        MsProdutosProductResponse response;
        try {
            response = restClient.get()
                    .uri("/products/{slug}", slug)
                    .retrieve()
                    .body(MsProdutosProductResponse.class);
        } catch (HttpClientErrorException.NotFound notFound) {
            return Optional.empty();
        } catch (RestClientException exception) {
            throw new ProductCatalogUnavailableException(slug, exception);
        }
        // Product invariants are enforced by ms-produtos; here we only guard against an empty body.
        if (response == null) {
            throw new ProductCatalogUnavailableException(
                    slug, new IllegalStateException("Empty product payload from ms-produtos")
            );
        }
        return Optional.of(new Product(
                response.slug(), response.name(), response.description(), response.price(), response.currency()
        ));
    }

    /**
     * Called only while the circuit is OPEN (the call did not reach ms-produtos). Returns no data:
     * it just reports the catalog as unavailable, like any other failure.
     */
    private Optional<Product> circuitOpen(String slug, CallNotPermittedException exception) {
        throw new ProductCatalogUnavailableException(slug, exception);
    }
}
