package com.elciocestari.mspayment.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The publisher against a real RabbitMQ (Testcontainers): a pending event is sent with publisher confirms and
 * marked published; an event the broker cannot route to any queue stays pending until a queue exists.
 */
@SpringBootTest(properties = {
        "payment.outbox.publisher.enabled=true",
        "payment.outbox.publisher.interval=100ms"
})
@AutoConfigureMockMvc
class OutboxPublisherTest {
    @ServiceConnection
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.1-management-alpine");

    static {
        RABBIT.start();
    }

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbcClient;
    @Autowired
    private AmqpAdmin amqpAdmin;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private TopicExchange paymentsExchange;
    @Autowired
    private JsonMapper jsonMapper;

    private String queue;

    @AfterEach
    void deleteQueue() {
        if (queue != null) {
            amqpAdmin.deleteQueue(queue);
        }
    }

    @Test
    void publishesTheResultWithPublisherConfirmsAndMarksItPublished() throws Exception {
        bindQueue();
        UUID cartId = UUID.randomUUID();
        String key = UUID.randomUUID().toString();

        pay(key, cartId);

        Message message = awaitMessageFor(cartId);
        assertEquals("payment.approved", message.getMessageProperties().getReceivedRoutingKey());
        assertEquals(MessagingConfiguration.EXCHANGE, message.getMessageProperties().getReceivedExchange());
        assertEquals("application/json", message.getMessageProperties().getContentType());
        JsonNode json = jsonMapper.readTree(new String(message.getBody(), StandardCharsets.UTF_8));
        assertEquals(key, json.path("idempotencyKey").asString());
        assertEquals("APPROVED", json.path("status").asString());
        // message id = event id, so a consumer can recognise a redelivery
        assertEquals(json.path("eventId").asString(), message.getMessageProperties().getMessageId());

        awaitPublished(cartId);
    }

    @Test
    void eventThatNoQueueReceivesStaysPendingUntilAQueueIsBound() throws Exception {
        UUID cartId = UUID.randomUUID();

        pay(UUID.randomUUID().toString(), cartId);

        // confirmed by the broker but returned as unroutable: not marked published
        Thread.sleep(1_000);
        assertNull(publishedAt(cartId));

        bindQueue();
        assertNotNull(awaitMessageFor(cartId));
        awaitPublished(cartId);
    }

    private void bindQueue() {
        queue = "test.payments." + UUID.randomUUID();
        Queue testQueue = new Queue(queue, true, false, false); // RabbitMQ 4 deprecates transient shared queues
        amqpAdmin.declareQueue(testQueue);
        amqpAdmin.declareBinding(BindingBuilder.bind(testQueue).to(paymentsExchange).with("payment.*"));
    }

    private void pay(String key, UUID cartId) throws Exception {
        mockMvc.perform(post("/payments")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cartId":"%s","amount":59.90,"currency":"BRL","method":{"name":"Pix","type":"PIX"}}
                                """.formatted(cartId)))
                .andExpect(status().isCreated());
    }

    /** Other test classes share the database and leave events pending: skip until the one for this cart. */
    private Message awaitMessageFor(UUID cartId) {
        Instant deadline = Instant.now().plus(TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            Message message = rabbitTemplate.receive(queue, 500);
            if (message != null && new String(message.getBody(), StandardCharsets.UTF_8).contains(cartId.toString())) {
                return message;
            }
        }
        return fail("No event received for cart " + cartId);
    }

    private void awaitPublished(UUID cartId) throws InterruptedException {
        Instant deadline = Instant.now().plus(TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            if (publishedAt(cartId) != null) {
                return;
            }
            Thread.sleep(100);
        }
        fail("Event of cart " + cartId + " was not marked published");
    }

    private Object publishedAt(UUID cartId) {
        return jdbcClient.sql("""
                        select o.published_at from payment_outbox o join payment p on p.payment_id = o.payment_id
                        where p.cart_id = :cartId
                        """)
                .param("cartId", cartId)
                .query((rs, row) -> Optional.ofNullable(rs.getTimestamp("published_at")))
                .single()
                .orElse(null);
    }
}
