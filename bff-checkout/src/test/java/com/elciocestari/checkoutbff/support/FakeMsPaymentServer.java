package com.elciocestari.checkoutbff.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Minimal stand-in for ms-payment used by the BFF integration tests. Serves the same contract,
 * {@code POST /payments}, with the same simulated rule: cards ending in {@code 0002} are declined, Pix gets a code.
 * {@link #mode(Mode)} simulates failures, and {@link #lastRequest()} exposes what the BFF sent.
 */
public final class FakeMsPaymentServer {
    public enum Mode { NORMAL, SERVER_ERROR, SLOW, REJECT }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private volatile Mode mode = Mode.NORMAL;
    private volatile long slowMillis = 1_000;
    private volatile String lastRequest;

    private FakeMsPaymentServer(HttpServer server) {
        this.server = server;
    }

    public static FakeMsPaymentServer start() {
        try {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            FakeMsPaymentServer fake = new FakeMsPaymentServer(httpServer);
            httpServer.createContext("/payments", exchange -> {
                fake.requests.incrementAndGet();
                String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                fake.lastRequest = requestBody;
                int status;
                String body;
                switch (fake.mode) {
                    case SERVER_ERROR -> {
                        status = 500;
                        body = "{\"code\":\"UNEXPECTED_ERROR\",\"message\":\"Unexpected error\"}";
                    }
                    case REJECT -> {
                        status = 400;
                        body = "{\"code\":\"INVALID_REQUEST\",\"message\":\"Invalid request\"}";
                    }
                    case SLOW -> {
                        sleep(fake.slowMillis);
                        status = 201;
                        body = process(requestBody);
                    }
                    default -> {
                        status = 201;
                        body = process(requestBody);
                    }
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(bytes);
                } catch (IOException clientGone) {
                    // the BFF may have given up (read timeout) before the slow answer was written
                }
            });
            // one thread per request: a slow (timeout) answer must not block the next test's request
            httpServer.setExecutor(Executors.newCachedThreadPool());
            httpServer.start();
            return fake;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static String process(String requestBody) {
        JsonNode request = JSON.readTree(requestBody);
        boolean pix = "PIX".equals(request.path("method").path("type").asString());
        String lastDigits = pix ? null : request.path("card").path("lastDigits").asString();
        boolean approved = pix || !"0002".equals(lastDigits);
        String pixCode = pix ? "PIX-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT) : null;
        return """
                {"paymentId":"%s","cartId":"%s","status":"%s","method":"%s","amount":%s,"currency":"%s",\
                "lastDigits":%s,"pixCode":%s,"processedAt":"%s"}
                """.formatted(
                UUID.randomUUID(),
                request.path("cartId").asString(),
                approved ? "APPROVED" : "DECLINED",
                request.path("method").path("name").asString(),
                request.path("amount").decimalValue().toPlainString(),
                request.path("currency").asString(),
                lastDigits == null ? "null" : "\"" + lastDigits + "\"",
                pixCode == null ? "null" : "\"" + pixCode + "\"",
                Instant.now()
        );
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    public String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    public void mode(Mode mode) {
        this.mode = mode;
    }

    /** Body of the last {@code POST /payments} received, exactly as sent by the BFF. */
    public String lastRequest() {
        return lastRequest;
    }

    /** Number of requests received so far. */
    public int requests() {
        return requests.get();
    }
}
