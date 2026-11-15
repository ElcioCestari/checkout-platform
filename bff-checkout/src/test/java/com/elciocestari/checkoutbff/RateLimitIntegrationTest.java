package com.elciocestari.checkoutbff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.support.FakeMsMeiosPagamentoServer;
import com.elciocestari.checkoutbff.support.FakeMsPaymentServer;
import com.elciocestari.checkoutbff.support.FakeMsProdutosServer;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

/**
 * Checkout limited by {@code @RateLimiter} to 2 requests per hour. The limit is global (shared by every
 * client), so each test starts with a fresh Spring context and therefore a fresh rate limiter.
 */
@SpringBootTest(properties = {
        "resilience4j.ratelimiter.instances.checkout.limit-for-period=2",
        "resilience4j.ratelimiter.instances.checkout.limit-refresh-period=1h"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class RateLimitIntegrationTest {
    private static final FakeMsProdutosServer MS_PRODUTOS = FakeMsProdutosServer.start();
    private static final FakeMsMeiosPagamentoServer MS_MEIOS_PAGAMENTO = FakeMsMeiosPagamentoServer.start();
    private static final FakeMsPaymentServer MS_PAYMENT = FakeMsPaymentServer.start();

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

    @Test
    void requestsWithinLimitReachCheckoutAndExtraOneReturns429WithErrorContract() throws Exception {
        checkout(UUID.randomUUID().toString())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("CART_NOT_FOUND"));
        checkout(UUID.randomUUID().toString())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("CART_NOT_FOUND"));

        checkout(UUID.randomUUID().toString())
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.displayType").value("BLOCK"))
                .andExpect(jsonPath("$.errorCode").value("TOO_MANY_REQUESTS"))
                .andExpect(jsonPath("$.cartId").doesNotExist())
                .andExpect(jsonPath("$.frontendError.code").value("P-1013"))
                .andExpect(jsonPath("$.frontendError.title").isString())
                .andExpect(jsonPath("$.frontendError.primaryButton.url").value("RETRY"));
    }

    @Test
    void blockedRequestDoesNotProcessCheckout() throws Exception {
        String cartId = preCheckout();
        checkout(UUID.randomUUID().toString());
        checkout(UUID.randomUUID().toString());

        checkout(cartId).andExpect(status().isTooManyRequests());

        assertEquals(CartStatus.PENDING, cartRepository.findById(UUID.fromString(cartId)).orElseThrow().status());
    }

    @Test
    void otherEndpointsAreNotLimited() throws Exception {
        checkout(UUID.randomUUID().toString());
        checkout(UUID.randomUUID().toString());
        checkout(UUID.randomUUID().toString()).andExpect(status().isTooManyRequests());

        for (int i = 0; i < 5; i++) {
            preCheckout();
        }
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    private String preCheckout() throws Exception {
        String body = mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"products":[{"slug":"premium"}]}
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).get("cartId").asText();
    }

    private ResultActions checkout(String cartId) throws Exception {
        return mockMvc.perform(post("/operations/checkout")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"cartId":"%s","paymentMethod":{"name":"Pix"}}
                        """.formatted(cartId)));
    }
}
