package com.elciocestari.msmeiospagamento.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentMethodControllerTest {
    @Autowired
    private MockMvc mockMvc;

    @Test
    void returnsAvailablePaymentMethods() throws Exception {
        mockMvc.perform(get("/payment-methods"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].name").value("Cartão de Crédito"))
                .andExpect(jsonPath("$[0].type").value("CREDIT_CARD"))
                .andExpect(jsonPath("$[1].name").value("Cartão de Débito"))
                .andExpect(jsonPath("$[1].type").value("DEBIT_CARD"))
                .andExpect(jsonPath("$[2].name").value("Pix"))
                .andExpect(jsonPath("$[2].type").value("PIX"));
    }

    @Test
    void returns404ForUnknownRoute() throws Exception {
        mockMvc.perform(get("/unknown"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void returns405ForUnsupportedMethod() throws Exception {
        mockMvc.perform(post("/payment-methods"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }
}
