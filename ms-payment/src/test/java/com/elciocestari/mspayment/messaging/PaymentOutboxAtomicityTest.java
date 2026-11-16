package com.elciocestari.mspayment.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The result and its event are one transaction: if the event cannot be written, the result is not recorded either.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentOutboxAtomicityTest {
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbcClient;
    @MockitoBean
    private PaymentOutbox outbox;

    @Test
    void resultIsNotRecordedWhenItsEventCannotBeWritten() throws Exception {
        UUID cartId = UUID.randomUUID();
        doThrow(new IllegalStateException("outbox down")).when(outbox).add(any());

        mockMvc.perform(post("/payments")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cartId":"%s","amount":39.90,"currency":"BRL",
                                 "method":{"name":"Cartão de Crédito","type":"CREDIT_CARD"},"card":{"lastDigits":"4242"}}
                                """.formatted(cartId)))
                .andExpect(status().isInternalServerError());

        // the update to APPROVED rolled back with the failed event: the attempt is still PROCESSING
        assertEquals("PROCESSING", jdbcClient.sql("select status from payment where cart_id = :cartId")
                .param("cartId", cartId).query(String.class).single());
    }
}
