package com.elciocestari.checkoutbff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.support.FakeMsMeiosPagamentoServer;
import com.elciocestari.checkoutbff.support.FakeMsProdutosServer;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

/**
 * ms-payment not running (connection refused): the payment was certainly not processed, so the BFF answers
 * with the error contract and releases the cart for a new attempt.
 */
@SpringBootTest(properties = "clients.ms-payment.base-url=http://localhost:1")
@AutoConfigureMockMvc
class PaymentServiceDownIntegrationTest {
    private static final FakeMsProdutosServer MS_PRODUTOS = FakeMsProdutosServer.start();
    private static final FakeMsMeiosPagamentoServer MS_MEIOS_PAGAMENTO = FakeMsMeiosPagamentoServer.start();

    @DynamicPropertySource
    static void clientProperties(DynamicPropertyRegistry registry) {
        registry.add("clients.ms-produtos.base-url", MS_PRODUTOS::baseUrl);
        registry.add("clients.ms-meios-pagamento.base-url", MS_MEIOS_PAGAMENTO::baseUrl);
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private CartRepositoryPort cartRepository;

    @Test
    void paymentServiceDownReturnsErrorContractAndReleasesCart() throws Exception {
        String body = mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"products\":[{\"slug\":\"premium\"}]}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String cartId = objectMapper.readTree(body).get("cartId").asString();

        mockMvc.perform(post("/operations/checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cartId\":\"" + cartId + "\",\"paymentMethod\":{\"name\":\"Pix\"}}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.displayType").value("BLOCK"))
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.cartId").value(cartId))
                .andExpect(jsonPath("$.frontendError.code").value("P-1014"))
                .andExpect(jsonPath("$.frontendError.primaryButton.url").value("RETRY"));

        assertEquals(CartStatus.PENDING,
                cartRepository.findById(UUID.fromString(cartId)).orElseThrow().status());
    }
}
