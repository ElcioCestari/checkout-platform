package com.elciocestari.mspayment.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

/**
 * HTTP contract of {@code POST /payments} against a real PostgreSQL (Testcontainers), including idempotency.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentControllerTest {
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbcClient;

    @Test
    void approvedCardPaymentReturns201AndIsPersistedWithoutCardData() throws Exception {
        String cartId = UUID.randomUUID().toString();

        pay("""
                {"cartId":"%s","amount":39.90,"currency":"BRL",
                 "method":{"name":"Cartão de Crédito","type":"CREDIT_CARD"},"card":{"lastDigits":"4242"}}
                """.formatted(cartId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentId").isString())
                .andExpect(jsonPath("$.cartId").value(cartId))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.method").value("Cartão de Crédito"))
                .andExpect(jsonPath("$.amount").value(39.90))
                .andExpect(jsonPath("$.currency").value("BRL"))
                .andExpect(jsonPath("$.lastDigits").value("4242"))
                .andExpect(jsonPath("$.pixCode").doesNotExist())
                .andExpect(jsonPath("$.processedAt").isString());

        Map<String, Object> row = jdbcClient.sql("select * from payment where cart_id = :cartId")
                .param("cartId", UUID.fromString(cartId))
                .query().singleRow();
        assertEquals("APPROVED", row.get("status"));
        assertEquals("4242", row.get("card_last_digits"));
        assertEquals("CREDIT_CARD", row.get("method_type"));
        assertEquals(UUID.class, row.get("idempotency_key").getClass());
    }

    @Test
    void cardEndingIn0002IsDeclinedAndRecorded() throws Exception {
        String cartId = UUID.randomUUID().toString();

        pay("""
                {"cartId":"%s","amount":19.90,"currency":"BRL",
                 "method":{"name":"Cartão de Débito","type":"DEBIT_CARD"},"card":{"lastDigits":"0002"}}
                """.formatted(cartId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.lastDigits").value("0002"));

        assertEquals("DECLINED", jdbcClient.sql("select status from payment where cart_id = :cartId")
                .param("cartId", UUID.fromString(cartId)).query(String.class).single());
    }

    @Test
    void approvedPixPaymentReturnsSimulatedCode() throws Exception {
        pay("""
                {"cartId":"%s","amount":59.90,"currency":"BRL","method":{"name":"Pix","type":"PIX"}}
                """.formatted(UUID.randomUUID()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.lastDigits").doesNotExist())
                .andExpect(jsonPath("$.pixCode").value(org.hamcrest.Matchers.matchesPattern("PIX-[0-9A-F]{8}")));
    }

    @Test
    void invalidRequestReturns400() throws Exception {
        pay("""
                {"cartId":"%s","amount":39.90,"currency":"BRL",
                 "method":{"name":"Cartão de Crédito","type":"CREDIT_CARD"},"card":{"lastDigits":"4111111111114242"}}
                """.formatted(UUID.randomUUID()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        pay("""
                {"cartId":"not-a-uuid","amount":39.90,"currency":"BRL","method":{"name":"Pix","type":"PIX"}}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        pay("""
                {"cartId":"%s","amount":39.90,"currency":"BRL","method":{"name":"Boleto","type":"BANK_SLIP"}}
                """.formatted(UUID.randomUUID()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void malformedJsonReturns400() throws Exception {
        pay("{").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void unknownRouteAndWrongMethodReturnErrorContract() throws Exception {
        mockMvc.perform(get("/unknown"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        mockMvc.perform(get("/payments"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void repeatedKeyAfterApprovalReturns200WithOriginalResultAndKeepsASingleAttempt() throws Exception {
        String key = UUID.randomUUID().toString();
        String cartId = UUID.randomUUID().toString();
        String body = pixBody(cartId);

        String first = pay(key, body)
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andReturn().getResponse().getContentAsString();
        String repeated = pay(key, body)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andReturn().getResponse().getContentAsString();

        // same paymentId, same Pix code and same processedAt: the stored result, not a new charge
        assertEquals(first, repeated);
        assertEquals(1, attempts(key));
    }

    @Test
    void repeatedKeyAfterDeclineReturnsOriginalDecline() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = """
                {"cartId":"%s","amount":19.90,"currency":"BRL",
                 "method":{"name":"Cartão de Débito","type":"DEBIT_CARD"},"card":{"lastDigits":"0002"}}
                """.formatted(UUID.randomUUID());

        pay(key, body).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DECLINED"));
        pay(key, body)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("DECLINED"));
        assertEquals(1, attempts(key));
    }

    @Test
    void reusedKeyWithDifferentDataReturns409Conflict() throws Exception {
        String key = UUID.randomUUID().toString();
        String cartId = UUID.randomUUID().toString();
        pay(key, pixBody(cartId)).andExpect(status().isCreated());

        pay(key, """
                {"cartId":"%s","amount":99.90,"currency":"BRL","method":{"name":"Pix","type":"PIX"}}
                """.formatted(cartId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_CONFLICT"));
        assertEquals(1, attempts(key));
    }

    @Test
    void attemptStillProcessingReturns409InProgressWithoutCharging() throws Exception {
        String key = UUID.randomUUID().toString();
        UUID cartId = UUID.randomUUID();
        jdbcClient.sql("""
                        insert into payment (payment_id, idempotency_key, cart_id, method_name, method_type, amount,
                                             currency, status)
                        values (:id, :key, :cartId, 'Pix', 'PIX', 59.90, 'BRL', 'PROCESSING')
                        """)
                .param("id", UUID.randomUUID()).param("key", UUID.fromString(key)).param("cartId", cartId)
                .update();

        pay(key, pixBody(cartId.toString()))
                .andExpect(status().isConflict())
                .andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.code").value("PAYMENT_IN_PROGRESS"));

        assertEquals("PROCESSING", jdbcClient.sql("select status from payment where idempotency_key = :key")
                .param("key", UUID.fromString(key)).query(String.class).single());
    }

    @Test
    void missingOrInvalidIdempotencyKeyReturns400() throws Exception {
        String cartId = UUID.randomUUID().toString();
        mockMvc.perform(post("/payments").contentType(MediaType.APPLICATION_JSON).content(pixBody(cartId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        pay("not-a-uuid", pixBody(cartId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        assertEquals(0, jdbcClient.sql("select count(*) from payment where cart_id = :cartId")
                .param("cartId", UUID.fromString(cartId)).query(Integer.class).single());
    }

    private static String pixBody(String cartId) {
        return """
                {"cartId":"%s","amount":59.90,"currency":"BRL","method":{"name":"Pix","type":"PIX"}}
                """.formatted(cartId);
    }

    private int attempts(String key) {
        return jdbcClient.sql("select count(*) from payment where idempotency_key = :key")
                .param("key", UUID.fromString(key)).query(Integer.class).single();
    }

    private ResultActions pay(String body) throws Exception {
        return pay(UUID.randomUUID().toString(), body);
    }

    private ResultActions pay(String idempotencyKey, String body) throws Exception {
        return mockMvc.perform(post("/payments")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }
}
