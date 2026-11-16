package com.elciocestari.checkoutbff.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Minimal stand-in for ms-payment used by the BFF integration tests. Serves the same contract,
 * {@code POST /payments} with {@code Idempotency-Key}, with the same simulated rule (cards ending in {@code 0002} are
 * declined, Pix gets a code) and the same idempotency: one gateway execution per key, the stored result for a
 * repeated key (200), 409 while the key is in progress or when it is reused with other data.
 * <p>
 * {@link #mode(Mode)} simulates failures; {@link #gatewayExecutions(String)} tells how many times the simulated
 * gateway ran for a key.
 */
public final class FakeMsPaymentServer {
    public enum Mode { NORMAL, SERVER_ERROR, SLOW, REJECT }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> gatewayExecutions = new ConcurrentHashMap<>();
    private volatile Mode mode = Mode.NORMAL;
    private volatile long slowMillis = 1_000;
    private volatile String lastRequest;
    private volatile String lastIdempotencyKey;

    /** @param result response body once processed; {@code null} while in progress */
    private record Attempt(String fingerprint, String result) {
    }

    private FakeMsPaymentServer(HttpServer server) {
        this.server = server;
    }

    public static FakeMsPaymentServer start() {
        try {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            FakeMsPaymentServer fake = new FakeMsPaymentServer(httpServer);
            httpServer.createContext("/payments", fake::handle);
            // one thread per request: a slow (timeout) answer must not block the next request
            httpServer.setExecutor(Executors.newCachedThreadPool());
            httpServer.start();
            return fake;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        requests.incrementAndGet();
        String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
        lastRequest = requestBody;
        lastIdempotencyKey = key;

        switch (mode) {
            case SERVER_ERROR -> respond(exchange, 500, "{\"code\":\"UNEXPECTED_ERROR\",\"message\":\"Unexpected error\"}");
            case REJECT -> respond(exchange, 400, "{\"code\":\"INVALID_REQUEST\",\"message\":\"Invalid request\"}");
            default -> {
                if (key == null) {
                    respond(exchange, 400, "{\"code\":\"INVALID_REQUEST\",\"message\":\"Idempotency-Key required\"}");
                    return;
                }
                String fingerprint = fingerprint(requestBody);
                Attempt existing = attempts.putIfAbsent(key, new Attempt(fingerprint, null));
                if (existing != null) {
                    if (!existing.fingerprint().equals(fingerprint)) {
                        respond(exchange, 409, "{\"code\":\"IDEMPOTENCY_KEY_CONFLICT\",\"message\":\"conflict\"}");
                    } else if (existing.result() == null) {
                        respond(exchange, 409, "{\"code\":\"PAYMENT_IN_PROGRESS\",\"message\":\"in progress\"}");
                    } else {
                        exchange.getResponseHeaders().set("Idempotent-Replayed", "true");
                        respond(exchange, 200, existing.result());
                    }
                    return;
                }
                if (mode == Mode.SLOW) {
                    sleep(slowMillis);
                }
                gatewayExecutions.computeIfAbsent(key, ignored -> new AtomicInteger()).incrementAndGet();
                String result = process(requestBody);
                attempts.put(key, new Attempt(fingerprint, result));
                respond(exchange, 201, result);
            }
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        } catch (IOException clientGone) {
            // the BFF may have given up (read timeout) before the slow answer was written
        }
    }

    private static String fingerprint(String requestBody) {
        JsonNode request = JSON.readTree(requestBody);
        return String.join("|",
                request.path("cartId").asString(),
                request.path("amount").decimalValue().stripTrailingZeros().toPlainString(),
                request.path("currency").asString(),
                request.path("method").path("name").asString(),
                request.path("method").path("type").asString(),
                lastDigitsOrEmpty(request)
        );
    }

    private static String lastDigitsOrEmpty(JsonNode request) {
        JsonNode lastDigits = request.path("card").path("lastDigits");
        return lastDigits.isMissingNode() || lastDigits.isNull() ? "" : lastDigits.asString();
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

    /** How long a {@link Mode#SLOW} request takes before the gateway runs. */
    public long slowMillis() {
        return slowMillis;
    }

    /** Body of the last {@code POST /payments} received, exactly as sent by the BFF. */
    public String lastRequest() {
        return lastRequest;
    }

    /** {@code Idempotency-Key} header of the last request received. */
    public String lastIdempotencyKey() {
        return lastIdempotencyKey;
    }

    /** Number of requests received so far. */
    public int requests() {
        return requests.get();
    }

    /** How many times the simulated gateway charged the given key (0 if never). */
    public int gatewayExecutions(String idempotencyKey) {
        AtomicInteger executions = gatewayExecutions.get(idempotencyKey);
        return executions == null ? 0 : executions.get();
    }
}
