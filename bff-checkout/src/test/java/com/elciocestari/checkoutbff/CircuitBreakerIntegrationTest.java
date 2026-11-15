package com.elciocestari.checkoutbff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.elciocestari.checkoutbff.support.FakeMsMeiosPagamentoServer;
import com.elciocestari.checkoutbff.support.FakeMsProdutosServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Circuit breakers through the real Spring proxy ({@code @CircuitBreaker}) and HTTP stack.
 * Each circuit opens after 2 failed calls. The ms-produtos circuit stays OPEN for an hour; the
 * ms-meios-pagamento one waits only 500ms, so its recovery (HALF_OPEN) is tested with a short pause.
 * Circuits are reset before each test.
 */
@SpringBootTest(properties = {
        "resilience4j.circuitbreaker.instances.ms-produtos.sliding-window-size=2",
        "resilience4j.circuitbreaker.instances.ms-produtos.minimum-number-of-calls=2",
        "resilience4j.circuitbreaker.instances.ms-produtos.wait-duration-in-open-state=1h",
        "resilience4j.circuitbreaker.instances.ms-meios-pagamento.sliding-window-size=2",
        "resilience4j.circuitbreaker.instances.ms-meios-pagamento.minimum-number-of-calls=2",
        "resilience4j.circuitbreaker.instances.ms-meios-pagamento.wait-duration-in-open-state=500ms",
        "resilience4j.circuitbreaker.instances.ms-meios-pagamento.permitted-number-of-calls-in-half-open-state=1"
})
@AutoConfigureMockMvc
class CircuitBreakerIntegrationTest {
    private static final long WAIT_IN_OPEN_STATE_MILLIS = 500;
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
    private CircuitBreakerRegistry circuitBreakers;

    @BeforeEach
    void resetCircuits() {
        circuitBreakers.circuitBreaker("ms-produtos").reset();
        circuitBreakers.circuitBreaker("ms-meios-pagamento").reset();
    }

    @AfterEach
    void restorePaymentMethodsService() {
        MS_MEIOS_PAGAMENTO.unavailable(false);
    }

    @Test
    void normalCallsKeepCircuitClosed() throws Exception {
        preCheckout("premium").andExpect(status().isOk());
        preCheckout("premium").andExpect(status().isOk());

        assertEquals(CircuitBreaker.State.CLOSED, state("ms-produtos"));
        assertEquals(CircuitBreaker.State.CLOSED, state("ms-meios-pagamento"));
    }

    @Test
    void openPaymentMethodsCircuitFailsFastWithoutCallingServiceAndKeepsErrorContract() throws Exception {
        openPaymentMethodsCircuit();
        MS_MEIOS_PAGAMENTO.unavailable(false);
        int requestsBefore = MS_MEIOS_PAGAMENTO.requests();

        preCheckout("premium")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.displayType").value("BLOCK"))
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_METHODS_UNAVAILABLE"))
                .andExpect(jsonPath("$.frontendError.code").value("P-1012"))
                .andExpect(jsonPath("$.frontendError.primaryButton.url").value("RETRY"));
        assertEquals(requestsBefore, MS_MEIOS_PAGAMENTO.requests());
    }

    @Test
    void openCatalogCircuitFailsFastWithoutCallingServiceAndKeepsErrorContract() throws Exception {
        preCheckout("catalog-down").andExpect(status().isServiceUnavailable());
        preCheckout("catalog-down").andExpect(status().isServiceUnavailable());
        assertEquals(CircuitBreaker.State.OPEN, state("ms-produtos"));
        int requestsBefore = MS_PRODUTOS.requests();

        preCheckout("premium")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.displayType").value("BLOCK"))
                .andExpect(jsonPath("$.errorCode").value("PRODUCT_CATALOG_UNAVAILABLE"))
                .andExpect(jsonPath("$.frontendError.code").value("P-1011"));
        assertEquals(requestsBefore, MS_PRODUTOS.requests());
    }

    @Test
    void productNotFoundDoesNotOpenCatalogCircuit() throws Exception {
        for (int i = 0; i < 3; i++) {
            preCheckout("ultra")
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.errorCode").value("PRODUCT_NOT_FOUND"));
        }

        assertEquals(CircuitBreaker.State.CLOSED, state("ms-produtos"));
        preCheckout("premium").andExpect(status().isOk());
    }

    @Test
    void circuitsAreIndependent() throws Exception {
        openPaymentMethodsCircuit();

        assertEquals(CircuitBreaker.State.CLOSED, state("ms-produtos"));
    }

    @Test
    void afterWaitDurationTrialCallClosesCircuitWhenServiceRecovered() throws Exception {
        openPaymentMethodsCircuit();
        MS_MEIOS_PAGAMENTO.unavailable(false);

        Thread.sleep(WAIT_IN_OPEN_STATE_MILLIS + 200);
        preCheckout("premium").andExpect(status().isOk());

        assertEquals(CircuitBreaker.State.CLOSED, state("ms-meios-pagamento"));
    }

    @Test
    void afterWaitDurationFailedTrialCallReopensCircuit() throws Exception {
        openPaymentMethodsCircuit();

        Thread.sleep(WAIT_IN_OPEN_STATE_MILLIS + 200);
        int requestsBefore = MS_MEIOS_PAGAMENTO.requests();
        preCheckout("premium").andExpect(status().isServiceUnavailable());

        assertEquals(requestsBefore + 1, MS_MEIOS_PAGAMENTO.requests()); // the trial call reached the service
        assertEquals(CircuitBreaker.State.OPEN, state("ms-meios-pagamento"));
    }

    private void openPaymentMethodsCircuit() throws Exception {
        MS_MEIOS_PAGAMENTO.unavailable(true);
        preCheckout("premium").andExpect(status().isServiceUnavailable());
        preCheckout("premium").andExpect(status().isServiceUnavailable());
        assertEquals(CircuitBreaker.State.OPEN, state("ms-meios-pagamento"));
    }

    private CircuitBreaker.State state(String name) {
        return circuitBreakers.circuitBreaker(name).getState();
    }

    private ResultActions preCheckout(String slug) throws Exception {
        return mockMvc.perform(post("/operations/pre-checkout")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"products":[{"slug":"%s"}]}
                        """.formatted(slug)));
    }
}
