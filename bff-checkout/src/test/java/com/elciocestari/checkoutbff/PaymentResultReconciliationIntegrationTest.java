package com.elciocestari.checkoutbff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.elciocestari.checkoutbff.application.ports.inbound.ReconcilePaymentUseCase;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.infrastructure.config.MessagingConfiguration;
import com.elciocestari.checkoutbff.support.FakeMsMeiosPagamentoServer;
import com.elciocestari.checkoutbff.support.FakeMsPaymentServer;
import com.elciocestari.checkoutbff.support.FakeMsProdutosServer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.ObjectMapper;

/**
 * Payment results published to a real RabbitMQ (Testcontainers) complete the carts in the real PostgreSQL. The
 * events are published by the test the way ms-payment does (exchange {@code payments}, JSON body).
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=true",
        "spring.rabbitmq.listener.simple.retry.initial-interval=50ms",
        "spring.rabbitmq.listener.simple.retry.max-retries=2",
        "clients.ms-payment.read-timeout=300ms",
        "resilience4j.circuitbreaker.instances.ms-payment.minimum-number-of-calls=1000",
        "resilience4j.ratelimiter.instances.checkout.limit-for-period=1000"
})
@AutoConfigureMockMvc
class PaymentResultReconciliationIntegrationTest {
    @ServiceConnection
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.1-management-alpine");

    static {
        RABBIT.start();
    }

    private static final FakeMsProdutosServer MS_PRODUTOS = FakeMsProdutosServer.start();
    private static final FakeMsMeiosPagamentoServer MS_MEIOS_PAGAMENTO = FakeMsMeiosPagamentoServer.start();
    private static final FakeMsPaymentServer MS_PAYMENT = FakeMsPaymentServer.start();
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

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
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private AmqpAdmin amqpAdmin;
    @MockitoSpyBean
    private ReconcilePaymentUseCase reconcilePayment;

    @BeforeEach
    void emptyDeadLetterQueue() {
        // the listener declared the topology when it connected
        awaitTrue(() -> amqpAdmin.getQueueProperties(MessagingConfiguration.DEAD_LETTER_QUEUE) != null);
        amqpAdmin.purgeQueue(MessagingConfiguration.DEAD_LETTER_QUEUE, false);
    }

    @AfterEach
    void restorePaymentService() {
        MS_PAYMENT.mode(FakeMsPaymentServer.Mode.NORMAL);
    }

    @Test
    void approvedResultCompletesACartLeftProcessingByATimeoutWithoutAnotherCheckout() throws Exception {
        String cartId = preCheckout();
        MS_PAYMENT.mode(FakeMsPaymentServer.Mode.SLOW);

        checkout(cartId)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_NOT_CONFIRMED"));
        assertEquals(CartStatus.PROCESSING, cartStatus(cartId));
        String key = MS_PAYMENT.lastIdempotencyKey();

        // ms-payment finishes after the BFF gave up and publishes the result
        publish("payment.approved", event(cartId, key, "APPROVED"));

        awaitTrue(() -> cartStatus(cartId) == CartStatus.APPROVED);
        // the user's next checkout sees the cart already paid instead of charging again
        checkout(cartId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DUPLICATE_PAYMENT"));
        Thread.sleep(MS_PAYMENT.slowMillis()); // let the slow fake answer before the next test
        assertEquals(1, MS_PAYMENT.gatewayExecutions(key));
    }

    @Test
    void resultOfACheckoutThatAlreadyAnsweredChangesNothing() throws Exception {
        String cartId = preCheckout();
        checkout(cartId).andExpect(status().isOk());
        String key = MS_PAYMENT.lastIdempotencyKey();

        // the event of the same attempt arrives after the HTTP answer, twice (at-least-once delivery)
        String event = event(cartId, key, "APPROVED");
        publish("payment.approved", event);
        publish("payment.approved", event);

        verify(reconcilePayment, timeout(TIMEOUT.toMillis()).times(2)).execute(any());
        assertEquals(CartStatus.APPROVED, cartStatus(cartId));
        assertNull(receiveDeadLetter(Duration.ofMillis(500)));
    }

    @Test
    void declinedResultReleasesTheCartForAnotherAttempt() throws Exception {
        String cartId = preCheckout();
        UUID key = UUID.randomUUID();
        cartRepository.claimPayment(UUID.fromString(cartId), key); // left PROCESSING, e.g. the BFF crashed

        publish("payment.declined", event(cartId, key.toString(), "DECLINED"));

        awaitTrue(() -> cartStatus(cartId) == CartStatus.PENDING);
        assertNull(cartRepository.findById(UUID.fromString(cartId)).orElseThrow().paymentAttemptKey());
    }

    @Test
    void invalidPayloadGoesToTheDeadLetterQueueWithoutRetries() {
        publish("payment.approved", "not json");

        assertNotNull(receiveDeadLetter(TIMEOUT));
        verify(reconcilePayment, times(0)).execute(any());
    }

    @Test
    void resultForAnUnknownCartGoesToTheDeadLetterQueueWithoutRetries() {
        String cartId = UUID.randomUUID().toString();

        publish("payment.approved", event(cartId, UUID.randomUUID().toString(), "APPROVED"));

        Message deadLetter = receiveDeadLetter(TIMEOUT);
        assertNotNull(deadLetter);
        assertEquals(true, new String(deadLetter.getBody(), StandardCharsets.UTF_8).contains(cartId));
        verify(reconcilePayment, times(1)).execute(any());
    }

    @Test
    void transientFailureIsRetried() throws Exception {
        String cartId = preCheckout();
        UUID key = UUID.randomUUID();
        cartRepository.claimPayment(UUID.fromString(cartId), key);
        doThrow(new IllegalStateException("database unavailable")).doCallRealMethod()
                .when(reconcilePayment).execute(any());

        publish("payment.approved", event(cartId, key.toString(), "APPROVED"));

        awaitTrue(() -> cartStatus(cartId) == CartStatus.APPROVED);
        verify(reconcilePayment, times(2)).execute(any());
    }

    @Test
    void failureThatPersistsGoesToTheDeadLetterQueueAfterTheRetries() throws Exception {
        String cartId = preCheckout();
        UUID key = UUID.randomUUID();
        cartRepository.claimPayment(UUID.fromString(cartId), key);
        doThrow(new IllegalStateException("database unavailable")).when(reconcilePayment).execute(any());

        publish("payment.approved", event(cartId, key.toString(), "APPROVED"));

        assertNotNull(receiveDeadLetter(TIMEOUT));
        verify(reconcilePayment, atLeast(3)).execute(any()); // first attempt + 2 retries
        assertEquals(CartStatus.PROCESSING, cartStatus(cartId));
    }

    private void publish(String routingKey, String body) {
        Message message = MessageBuilder.withBody(body.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setMessageId(UUID.randomUUID().toString())
                .build();
        rabbitTemplate.send(MessagingConfiguration.EXCHANGE, routingKey, message);
    }

    private static String event(String cartId, String key, String status) {
        return """
                {"eventId":"%s","eventType":"%s","paymentId":"%s","cartId":"%s","idempotencyKey":"%s",
                 "status":"%s","amount":39.90,"currency":"BRL","processedAt":"%s"}
                """.formatted(UUID.randomUUID(), "APPROVED".equals(status) ? "PaymentApproved" : "PaymentDeclined",
                UUID.randomUUID(), cartId, key, status, Instant.now());
    }

    private Message receiveDeadLetter(Duration wait) {
        return rabbitTemplate.receive(MessagingConfiguration.DEAD_LETTER_QUEUE, wait.toMillis());
    }

    private static void awaitTrue(Supplier<Boolean> condition) {
        Instant deadline = Instant.now().plus(TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            if (Boolean.TRUE.equals(condition.get())) {
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        fail("Condition not met within " + TIMEOUT);
    }

    private CartStatus cartStatus(String cartId) {
        return cartRepository.findById(UUID.fromString(cartId)).orElseThrow().status();
    }

    private String preCheckout() throws Exception {
        String body = mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"products\":[{\"slug\":\"premium\"}]}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("cartId").asString();
    }

    private org.springframework.test.web.servlet.ResultActions checkout(String cartId) throws Exception {
        return mockMvc.perform(post("/operations/checkout")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"cartId\":\"" + cartId + "\",\"paymentMethod\":{\"name\":\"Pix\"}}"));
    }
}
