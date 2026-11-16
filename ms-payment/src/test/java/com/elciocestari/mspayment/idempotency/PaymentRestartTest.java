package com.elciocestari.mspayment.idempotency;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.elciocestari.mspayment.MsPaymentApplication;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/**
 * The key and the result survive a restart: a payment is processed by one application instance, the instance is
 * stopped, and a new instance (same PostgreSQL) answers the repeated request with the stored result.
 */
class PaymentRestartTest {

    @Test
    void storedResultIsReturnedByANewInstanceAfterRestart() {
        String key = UUID.randomUUID().toString();
        String body = """
                {"cartId":"%s","amount":59.90,"currency":"BRL","method":{"name":"Pix","type":"PIX"}}
                """.formatted(UUID.randomUUID());

        ResponseEntity<String> first;
        try (ConfigurableApplicationContext instance = start()) {
            first = pay(instance, key, body);
        }
        assertEquals(201, first.getStatusCode().value());

        try (ConfigurableApplicationContext restarted = start()) {
            ResponseEntity<String> repeated = pay(restarted, key, body);

            assertEquals(200, repeated.getStatusCode().value());
            assertEquals("true", repeated.getHeaders().getFirst("Idempotent-Replayed"));
            // the Pix code is random per gateway call: an identical body proves the gateway did not run again
            assertEquals(first.getBody(), repeated.getBody());
        }
    }

    private static ConfigurableApplicationContext start() {
        // command-line argument: it overrides server.port of application.yaml (default properties would not)
        return new SpringApplicationBuilder(MsPaymentApplication.class).run("--server.port=0");
    }

    private static ResponseEntity<String> pay(ConfigurableApplicationContext instance, String key, String body) {
        int port = ((WebServerApplicationContext) instance).getWebServer().getPort();
        return RestClient.create("http://localhost:" + port).post().uri("/payments")
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toEntity(String.class);
    }
}
