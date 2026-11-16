package com.elciocestari.mspayment.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The outbox is written together with the payment result (real PostgreSQL, publisher off): one event per attempt,
 * none for a replay, and never any card data.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentOutboxTest {
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbcClient;
    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void approvedPaymentWritesOnePendingEventWithoutCardData() throws Exception {
        UUID cartId = UUID.randomUUID();
        String key = UUID.randomUUID().toString();

        pay(key, cardBody(cartId, "4242")).andExpect(status().isCreated());

        List<Map<String, Object>> events = events(cartId);
        assertEquals(1, events.size());
        Map<String, Object> event = events.getFirst();
        assertEquals("PaymentApproved", event.get("event_type"));
        assertEquals("payment.approved", event.get("routing_key"));
        assertNull(event.get("published_at"));

        String payload = (String) event.get("payload");
        JsonNode json = jsonMapper.readTree(payload);
        assertEquals(event.get("event_id").toString(), json.path("eventId").asString());
        assertEquals("PaymentApproved", json.path("eventType").asString());
        assertEquals(cartId.toString(), json.path("cartId").asString());
        assertEquals(key, json.path("idempotencyKey").asString());
        assertEquals("APPROVED", json.path("status").asString());
        assertEquals(0, new BigDecimal("39.90").compareTo(json.path("amount").decimalValue()));
        assertEquals("BRL", json.path("currency").asString());
        assertFalse(json.path("processedAt").isMissingNode());
        assertFalse(payload.contains("4242"), "the event must not carry card data");
        assertFalse(json.has("lastDigits"));
    }

    @Test
    void declinedPaymentWritesPaymentDeclinedEvent() throws Exception {
        UUID cartId = UUID.randomUUID();

        pay(UUID.randomUUID().toString(), cardBody(cartId, "0002")).andExpect(status().isCreated());

        List<Map<String, Object>> events = events(cartId);
        assertEquals(1, events.size());
        assertEquals("PaymentDeclined", events.getFirst().get("event_type"));
        assertEquals("payment.declined", events.getFirst().get("routing_key"));
    }

    @Test
    void replayedRequestDoesNotWriteASecondEvent() throws Exception {
        UUID cartId = UUID.randomUUID();
        String key = UUID.randomUUID().toString();

        pay(key, cardBody(cartId, "4242")).andExpect(status().isCreated());
        pay(key, cardBody(cartId, "4242")).andExpect(status().isOk());

        assertEquals(1, events(cartId).size());
    }

    private List<Map<String, Object>> events(UUID cartId) {
        return jdbcClient.sql("""
                        select o.event_id, o.event_type, o.routing_key, o.payload::text as payload, o.published_at
                        from payment_outbox o join payment p on p.payment_id = o.payment_id
                        where p.cart_id = :cartId
                        """)
                .param("cartId", cartId)
                .query()
                .listOfRows();
    }

    private ResultActions pay(String key, String body) throws Exception {
        return mockMvc.perform(post("/payments")
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private static String cardBody(UUID cartId, String lastDigits) {
        return """
                {"cartId":"%s","amount":39.90,"currency":"BRL",
                 "method":{"name":"Cartão de Crédito","type":"CREDIT_CARD"},"card":{"lastDigits":"%s"}}
                """.formatted(cartId, lastDigits);
    }
}
