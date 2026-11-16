package com.elciocestari.mspayment.idempotency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elciocestari.mspayment.gateway.SimulatedPaymentGateway;
import com.elciocestari.mspayment.gateway.SimulatedPaymentGateway.GatewayResult;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

/**
 * Concurrent requests with the same Idempotency-Key over real HTTP and a real PostgreSQL: the gateway runs once.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PaymentConcurrencyTest {
    @LocalServerPort
    private int port;

    @MockitoBean
    private SimulatedPaymentGateway gateway;

    private RestClient client;

    @BeforeEach
    void setUp() {
        client = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { }) // read 4xx/5xx as normal answers
                .build();
    }

    @Test
    void requestsArrivingWhileTheGatewayRunsGet409AndDoNotChargeAgain() throws Exception {
        CountDownLatch inGateway = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(gateway.charge(any())).thenAnswer(invocation -> {
            inGateway.countDown();
            release.await(10, TimeUnit.SECONDS);
            return new GatewayResult(true, "PIX-SLOW0001");
        });
        String key = UUID.randomUUID().toString();
        String body = pixBody(UUID.randomUUID());

        try (ExecutorService executor = Executors.newFixedThreadPool(4)) {
            Future<ResponseEntity<String>> owner = executor.submit(() -> pay(key, body));
            assertTrue(inGateway.await(10, TimeUnit.SECONDS));

            List<Future<ResponseEntity<String>>> concurrent = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                concurrent.add(executor.submit(() -> pay(key, body)));
            }
            for (Future<ResponseEntity<String>> response : concurrent) {
                ResponseEntity<String> answer = response.get(10, TimeUnit.SECONDS);
                assertEquals(409, answer.getStatusCode().value());
                assertTrue(answer.getBody().contains("PAYMENT_IN_PROGRESS"));
            }

            release.countDown();
            assertEquals(201, owner.get(10, TimeUnit.SECONDS).getStatusCode().value());
        }

        ResponseEntity<String> afterCompletion = pay(key, body);
        assertEquals(200, afterCompletion.getStatusCode().value());
        assertTrue(afterCompletion.getBody().contains("PIX-SLOW0001"));
        verify(gateway, times(1)).charge(any());
    }

    @Test
    void simultaneousRequestsWithSameKeyChargeOnce() throws Exception {
        when(gateway.charge(any())).thenReturn(new GatewayResult(true, "PIX-FAST0001"));
        String key = UUID.randomUUID().toString();
        String body = pixBody(UUID.randomUUID());
        int threads = 10;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> responses = new ArrayList<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                responses.add(executor.submit(() -> {
                    start.await();
                    return pay(key, body);
                }));
            }
            start.countDown();

            int created = 0;
            for (Future<ResponseEntity<String>> response : responses) {
                int status = response.get(10, TimeUnit.SECONDS).getStatusCode().value();
                assertTrue(status == 201 || status == 200 || status == 409, "unexpected status " + status);
                if (status == 201) {
                    created++;
                }
            }
            assertEquals(1, created);
        }
        verify(gateway, times(1)).charge(any());
    }

    private ResponseEntity<String> pay(String key, String body) {
        return client.post().uri("/payments")
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toEntity(String.class);
    }

    private static String pixBody(UUID cartId) {
        return """
                {"cartId":"%s","amount":59.90,"currency":"BRL","method":{"name":"Pix","type":"PIX"}}
                """.formatted(cartId);
    }
}
