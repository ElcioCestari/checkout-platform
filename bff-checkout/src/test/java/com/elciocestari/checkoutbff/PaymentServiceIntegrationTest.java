package com.elciocestari.checkoutbff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.support.FakeMsMeiosPagamentoServer;
import com.elciocestari.checkoutbff.support.FakeMsPaymentServer;
import com.elciocestari.checkoutbff.support.FakeMsProdutosServer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Checkout delegated to ms-payment over real HTTP (fake ms-payment server). The circuit breaker is kept closed
 * (high minimum number of calls) so each failure scenario is observed on its own; it has its own test.
 */
@SpringBootTest(properties = {
        "clients.ms-payment.read-timeout=300ms",
        "resilience4j.circuitbreaker.instances.ms-payment.minimum-number-of-calls=1000",
        "resilience4j.ratelimiter.instances.checkout.limit-for-period=1000"
})
@AutoConfigureMockMvc
class PaymentServiceIntegrationTest {
    private static final FakeMsProdutosServer MS_PRODUTOS = FakeMsProdutosServer.start();
    private static final FakeMsMeiosPagamentoServer MS_MEIOS_PAGAMENTO = FakeMsMeiosPagamentoServer.start();
    private static final FakeMsPaymentServer MS_PAYMENT = FakeMsPaymentServer.start();
    private static final String CREDIT_CARD = """
            {"name":"Cartão de Crédito","card":{"holderName":"Ana Souza","number":"%s","expiry":"12/30","cvv":"987"}}""";

    @DynamicPropertySource
    static void clientProperties(DynamicPropertyRegistry registry) {
        registry.add("clients.ms-produtos.base-url", MS_PRODUTOS::baseUrl);
        registry.add("clients.ms-meios-pagamento.base-url", MS_MEIOS_PAGAMENTO::baseUrl);
        registry.add("clients.ms-payment.base-url", MS_PAYMENT::baseUrl);
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private CartRepositoryPort cartRepository;

    @AfterEach
    void restorePaymentService() {
        MS_PAYMENT.mode(FakeMsPaymentServer.Mode.NORMAL);
    }

    @Test
    void delegatesPaymentWithAmountFromCartAndOnlyLastFourCardDigits() throws Exception {
        String cartId = preCheckout("premium", "basico");

        checkout(cartId, CREDIT_CARD.formatted("4111111111114242"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APROVADO"))
                .andExpect(jsonPath("$.paidAt").isString())
                .andExpect(jsonPath("$.payment.lastDigits").value("4242"))
                .andExpect(jsonPath("$.payment.amount").value(59.80));

        JsonNode sent = objectMapper.readTree(MS_PAYMENT.lastRequest());
        assertEquals(cartId, sent.path("cartId").asString());
        assertEquals("59.8", sent.path("amount").decimalValue().stripTrailingZeros().toPlainString());
        assertEquals("BRL", sent.path("currency").asString());
        assertEquals("CREDIT_CARD", sent.path("method").path("type").asString());
        assertEquals("4242", sent.path("card").path("lastDigits").asString());
        assertFalse(MS_PAYMENT.lastRequest().contains("4111111111114242"), "full card number must not be sent");
        assertFalse(MS_PAYMENT.lastRequest().contains("987"), "CVV must not be sent");
        assertFalse(MS_PAYMENT.lastRequest().contains("Ana Souza"), "holder name is not needed by ms-payment");
        assertEquals(CartStatus.APPROVED, cartStatus(cartId));
        String key = MS_PAYMENT.lastIdempotencyKey();
        assertEquals(attemptKey(cartId).toString(), key, "the key sent is the one persisted in the cart");
        assertEquals(1, MS_PAYMENT.gatewayExecutions(key));
    }

    @Test
    void declinedPaymentReleasesCartForAnotherAttempt() throws Exception {
        String cartId = preCheckout("premium");

        checkout(cartId, CREDIT_CARD.formatted("4000000000000002"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_DECLINED"))
                .andExpect(jsonPath("$.frontendError.code").value("P-1001"));
        assertEquals(CartStatus.PENDING, cartStatus(cartId));

        String declinedKey = MS_PAYMENT.lastIdempotencyKey();
        assertNull(attemptKey(cartId), "the declined attempt's key is cleared");

        checkout(cartId, "{\"name\":\"Pix\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payment.lastDigits").value(org.hamcrest.Matchers.matchesPattern("PIX-[0-9A-F]{8}")));
        assertEquals(CartStatus.APPROVED, cartStatus(cartId));
        String newKey = MS_PAYMENT.lastIdempotencyKey();
        assertNotEquals(declinedKey, newKey, "a new legitimate attempt gets a new key");
        assertEquals(1, MS_PAYMENT.gatewayExecutions(declinedKey));
        assertEquals(1, MS_PAYMENT.gatewayExecutions(newKey));
    }

    @Test
    void approvedCartIsNotSentToPaymentServiceAgain() throws Exception {
        String cartId = preCheckout("premium");
        checkout(cartId, "{\"name\":\"Pix\"}").andExpect(status().isOk());
        int requestsBefore = MS_PAYMENT.requests();

        checkout(cartId, "{\"name\":\"Pix\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DUPLICATE_PAYMENT"));
        assertEquals(requestsBefore, MS_PAYMENT.requests());
    }

    @Test
    void serverErrorKeepsCartProcessingBecauseThePaymentMayHaveBeenCharged() throws Exception {
        String cartId = preCheckout("premium");
        MS_PAYMENT.mode(FakeMsPaymentServer.Mode.SERVER_ERROR);

        checkout(cartId, "{\"name\":\"Pix\"}")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.displayType").value("BLOCK"))
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_NOT_CONFIRMED"))
                .andExpect(jsonPath("$.cartId").value(cartId))
                .andExpect(jsonPath("$.frontendError.code").value("P-1015"))
                .andExpect(jsonPath("$.frontendError.primaryButton.label").isString());
        assertEquals(CartStatus.PROCESSING, cartStatus(cartId));

        String key = MS_PAYMENT.lastIdempotencyKey();
        assertEquals(attemptKey(cartId).toString(), key);

        // repeating the checkout repeats the same attempt (same key): safe, ms-payment charges a key at most once
        MS_PAYMENT.mode(FakeMsPaymentServer.Mode.NORMAL);
        checkout(cartId, "{\"name\":\"Pix\"}").andExpect(status().isOk());
        assertEquals(key, MS_PAYMENT.lastIdempotencyKey());
        assertEquals(1, MS_PAYMENT.gatewayExecutions(key));
        assertEquals(CartStatus.APPROVED, cartStatus(cartId));
    }

    @Test
    void timeoutKeepsCartProcessingAndTheRepetitionReusesTheKeyWithoutChargingTwice() throws Exception {
        String cartId = preCheckout("premium");
        MS_PAYMENT.mode(FakeMsPaymentServer.Mode.SLOW);

        checkout(cartId, CREDIT_CARD.formatted("4111111111114242"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_NOT_CONFIRMED"));
        assertEquals(CartStatus.PROCESSING, cartStatus(cartId));
        String key = MS_PAYMENT.lastIdempotencyKey();
        assertEquals(attemptKey(cartId).toString(), key);

        // repeated while ms-payment is still processing the key: 409 in progress, nothing charged, cart kept
        checkout(cartId, CREDIT_CARD.formatted("4111111111114242"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DUPLICATE_PAYMENT"));
        assertEquals(CartStatus.PROCESSING, cartStatus(cartId));
        assertEquals(key, MS_PAYMENT.lastIdempotencyKey());

        // repeated after ms-payment recorded the result: the original approval is returned
        Thread.sleep(MS_PAYMENT.slowMillis() + 500);
        checkout(cartId, CREDIT_CARD.formatted("4111111111114242"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APROVADO"))
                .andExpect(jsonPath("$.payment.lastDigits").value("4242"));
        assertEquals(key, MS_PAYMENT.lastIdempotencyKey());
        assertEquals(1, MS_PAYMENT.gatewayExecutions(key), "the gateway ran once for the key");
        assertEquals(CartStatus.APPROVED, cartStatus(cartId));
    }

    @Test
    void repetitionUsesTheKeyPersistedInTheDatabaseAsAfterARestart() throws Exception {
        // state left by a previous BFF process that died after sending the attempt: only the database knows the key
        String cartId = preCheckout("premium");
        UUID persistedKey = UUID.randomUUID();
        assertTrue(cartRepository.claimPayment(UUID.fromString(cartId), persistedKey));

        checkout(cartId, "{\"name\":\"Pix\"}").andExpect(status().isOk());

        assertEquals(persistedKey.toString(), MS_PAYMENT.lastIdempotencyKey());
        assertEquals(CartStatus.APPROVED, cartStatus(cartId));
    }

    @Test
    void concurrentCheckoutsOfTheSameCartChargeOnce() throws Exception {
        String cartId = preCheckout("premium");
        MS_PAYMENT.mode(FakeMsPaymentServer.Mode.SLOW);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> statuses = new ArrayList<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 2; i++) {
                statuses.add(executor.submit(() -> {
                    start.await();
                    return checkout(cartId, "{\"name\":\"Pix\"}").andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> status : statuses) {
                results.add(status.get(10, TimeUnit.SECONDS));
            }
            // the read timeout (300ms) is shorter than the slow answer: the winner gets "not confirmed",
            // the other one is rejected as duplicate (claim lost, or key already in progress)
            assertTrue(results.contains(409), "one checkout must be rejected: " + results);
        }
        String key = attemptKey(cartId).toString();
        Thread.sleep(MS_PAYMENT.slowMillis() + 500);
        MS_PAYMENT.mode(FakeMsPaymentServer.Mode.NORMAL);
        checkout(cartId, "{\"name\":\"Pix\"}").andExpect(status().isOk());
        assertEquals(1, MS_PAYMENT.gatewayExecutions(key));
        assertEquals(CartStatus.APPROVED, cartStatus(cartId));
    }

    @Test
    void rejectedRequestReleasesCartBecauseNothingWasCharged() throws Exception {
        String cartId = preCheckout("premium");
        MS_PAYMENT.mode(FakeMsPaymentServer.Mode.REJECT);

        checkout(cartId, "{\"name\":\"Pix\"}")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.cartId").value(cartId))
                .andExpect(jsonPath("$.frontendError.code").value("P-1014"))
                .andExpect(jsonPath("$.frontendError.primaryButton.url").value("RETRY"));
        assertEquals(CartStatus.PENDING, cartStatus(cartId));

        MS_PAYMENT.mode(FakeMsPaymentServer.Mode.NORMAL);
        checkout(cartId, "{\"name\":\"Pix\"}").andExpect(status().isOk());
    }

    private UUID attemptKey(String cartId) {
        return cartRepository.findById(UUID.fromString(cartId)).orElseThrow().paymentAttemptKey();
    }

    private CartStatus cartStatus(String cartId) {
        return cartRepository.findById(UUID.fromString(cartId)).orElseThrow().status();
    }

    private String preCheckout(String... slugs) throws Exception {
        String products = String.join(",", java.util.Arrays.stream(slugs)
                .map(slug -> "{\"slug\":\"" + slug + "\"}").toList());
        String body = mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"products\":[" + products + "]}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("cartId").asString();
    }

    private ResultActions checkout(String cartId, String paymentMethod) throws Exception {
        return mockMvc.perform(post("/operations/checkout")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"cartId\":\"" + cartId + "\",\"paymentMethod\":" + paymentMethod + "}"));
    }
}
