package com.elciocestari.checkoutbff.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Minimal stand-in for ms-produtos used by the BFF integration tests, so the BFF suite runs
 * without the real service. Serves the same contract: {@code GET /products/{slug}}.
 * The slug {@code catalog-down} simulates a 500 from the catalog.
 */
public final class FakeMsProdutosServer {
    private static final Map<String, String> PRODUCTS = Map.of(
            "basico", product("basico", "Plano Básico", "Assinatura mensal com catálogo essencial", "19.90"),
            "premium", product("premium", "Plano Premium", "Assinatura mensal com catálogo completo", "39.90"),
            "familia", product("familia", "Plano Família",
                    "Assinatura mensal com catálogo completo para até 4 perfis", "59.90")
    );

    private final HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();

    private FakeMsProdutosServer(HttpServer server) {
        this.server = server;
    }

    public static FakeMsProdutosServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            FakeMsProdutosServer fake = new FakeMsProdutosServer(server);
            server.createContext("/products/", exchange -> {
                fake.requests.incrementAndGet();
                String slug = exchange.getRequestURI().getPath().substring("/products/".length());
                int status;
                String body;
                if ("catalog-down".equals(slug)) {
                    status = 500;
                    body = "{\"code\":\"UNEXPECTED_ERROR\",\"message\":\"Unexpected error\"}";
                } else if (PRODUCTS.containsKey(slug)) {
                    status = 200;
                    body = PRODUCTS.get(slug);
                } else {
                    status = 404;
                    body = "{\"code\":\"PRODUCT_NOT_FOUND\",\"message\":\"Product not found: " + slug + "\"}";
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(bytes);
                }
            });
            server.start();
            return fake;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    public String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    /** Number of requests received so far. */
    public int requests() {
        return requests.get();
    }

    private static String product(String slug, String name, String description, String price) {
        return """
                {"slug":"%s","name":"%s","description":"%s","price":%s,"currency":"BRL"}
                """.formatted(slug, name, description, price);
    }
}
