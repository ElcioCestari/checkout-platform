package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msprodutos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.elciocestari.checkoutbff.domain.exceptions.ProductCatalogUnavailableException;
import com.elciocestari.checkoutbff.domain.models.Product;
import java.io.IOException;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * HTTP mapping of the adapter. Created without Spring, so the circuit breaker annotation is inactive here;
 * the circuit breaker is tested through the Spring proxy in {@code CircuitBreakerIntegrationTest}.
 */
class MsProdutosProductCatalogAdapterTest {
    private static final String BASE_URL = "http://ms-produtos";
    private static final String PREMIUM_JSON = """
            {"slug":"premium","name":"Plano Premium","description":"Assinatura mensal com catálogo completo","price":39.90,"currency":"BRL"}
            """;

    private MockRestServiceServer server;
    private MsProdutosProductCatalogAdapter adapter;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        adapter = new MsProdutosProductCatalogAdapter(builder.build());
    }

    @Test
    void mapsProductReturnedByMsProdutos() {
        server.expect(requestTo(BASE_URL + "/products/premium"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(PREMIUM_JSON, MediaType.APPLICATION_JSON));

        Product product = adapter.findBySlug("premium").orElseThrow();

        assertEquals(new Product(
                "premium", "Plano Premium", "Assinatura mensal com catálogo completo",
                new BigDecimal("39.90"), "BRL"
        ), product);
        server.verify();
    }

    @Test
    void returnsEmptyWhenMsProdutosAnswers404() {
        server.expect(requestTo(BASE_URL + "/products/ultra"))
                .andRespond(withResourceNotFound()
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"PRODUCT_NOT_FOUND\",\"message\":\"Product not found: ultra\"}"));

        assertTrue(adapter.findBySlug("ultra").isEmpty());
        server.verify();
    }

    @Test
    void encodesSlugInPath() {
        server.expect(requestTo(BASE_URL + "/products/a%2Fb"))
                .andRespond(withResourceNotFound());

        assertTrue(adapter.findBySlug("a/b").isEmpty());
        server.verify();
    }

    @Test
    void throwsUnavailableOnServerError() {
        server.expect(requestTo(BASE_URL + "/products/premium")).andRespond(withServerError());

        assertThrows(ProductCatalogUnavailableException.class, () -> adapter.findBySlug("premium"));
    }

    @Test
    void throwsUnavailableOnConnectionFailure() {
        server.expect(requestTo(BASE_URL + "/products/premium")).andRespond(request -> {
            throw new IOException("Connection refused");
        });

        assertThrows(ProductCatalogUnavailableException.class, () -> adapter.findBySlug("premium"));
    }

    @Test
    void throwsUnavailableOnEmptyPayload() {
        server.expect(requestTo(BASE_URL + "/products/premium"))
                .andRespond(withSuccess());

        assertThrows(ProductCatalogUnavailableException.class, () -> adapter.findBySlug("premium"));
    }
}
