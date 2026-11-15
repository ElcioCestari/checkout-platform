package com.elciocestari.checkoutbff.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Minimal stand-in for ms-meios-pagamento used by the BFF integration tests, so the BFF suite runs
 * without the real service. Serves the same contract: {@code GET /payment-methods}.
 * {@link #unavailable(boolean)} makes it answer 500, simulating the service being down.
 */
public final class FakeMsMeiosPagamentoServer {
    private static final String PAYMENT_METHODS = """
            [{"name":"Cartão de Crédito","type":"CREDIT_CARD"},\
            {"name":"Cartão de Débito","type":"DEBIT_CARD"},\
            {"name":"Pix","type":"PIX"}]
            """;

    private final HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private volatile boolean unavailable;

    private FakeMsMeiosPagamentoServer(HttpServer server) {
        this.server = server;
    }

    public static FakeMsMeiosPagamentoServer start() {
        try {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            FakeMsMeiosPagamentoServer fake = new FakeMsMeiosPagamentoServer(httpServer);
            httpServer.createContext("/payment-methods", exchange -> {
                fake.requests.incrementAndGet();
                int status;
                String body;
                if (fake.unavailable) {
                    status = 500;
                    body = "{\"code\":\"UNEXPECTED_ERROR\",\"message\":\"Unexpected error\"}";
                } else {
                    status = 200;
                    body = PAYMENT_METHODS;
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(bytes);
                }
            });
            httpServer.start();
            return fake;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    public String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    public void unavailable(boolean unavailable) {
        this.unavailable = unavailable;
    }

    /** Number of requests received so far. */
    public int requests() {
        return requests.get();
    }
}
