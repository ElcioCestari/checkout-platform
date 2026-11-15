package com.elciocestari.mspayment.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
 * HTTP contract of {@code POST /payments} against a real PostgreSQL (Testcontainers).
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

    private ResultActions pay(String body) throws Exception {
        return mockMvc.perform(post("/payments").contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
