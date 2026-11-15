package com.elciocestari.checkoutbff;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.elciocestari.checkoutbff.support.FakeMsMeiosPagamentoServer;
import com.elciocestari.checkoutbff.support.FakeMsPaymentServer;
import com.elciocestari.checkoutbff.support.FakeMsProdutosServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

// Rate limit raised: this suite exercises many checkouts from the same client; the limit has its own test.
@SpringBootTest(properties = "resilience4j.ratelimiter.instances.checkout.limit-for-period=1000")
@AutoConfigureMockMvc
class CheckoutBffApplicationTests {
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

    @Test
    void contextLoads() {
    }

    @Test
    void preCheckoutAndCheckoutReturnExpectedContracts() throws Exception {
        String preCheckoutBody = mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"products":[{"slug":"premium"}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.products[0].name").value("Plano Premium"))
                .andExpect(jsonPath("$.paymentMethods.length()").value(3))
                .andExpect(jsonPath("$.paymentMethods[0].name").value("Cartão de Crédito"))
                .andExpect(jsonPath("$.paymentMethods[1].name").value("Cartão de Débito"))
                .andExpect(jsonPath("$.paymentMethods[2].name").value("Pix"))
                .andExpect(jsonPath("$.paymentMethods[0].type").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode preCheckout = objectMapper.readTree(preCheckoutBody);
        String cartId = preCheckout.get("cartId").asText();

        mockMvc.perform(post("/operations/checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cartId":"%s","paymentMethod":{"name":"Cartão de Crédito","card":{"holderName":"Maria Silva","number":"4111111111111234","expiry":"12/30","cvv":"123"}}}
                                """.formatted(cartId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cartId").value(cartId))
                .andExpect(jsonPath("$.status").value("APROVADO"))
                .andExpect(jsonPath("$.paidAt").isString())
                .andExpect(jsonPath("$.payment.method").value("Cartão de Crédito"))
                .andExpect(jsonPath("$.payment.lastDigits").value("1234"))
                .andExpect(jsonPath("$.payment.amount").value(39.90))
                .andExpect(jsonPath("$.payment.currency").value("BRL"))
                .andExpect(jsonPath("$.products[0].slug").value("premium"))
                .andExpect(jsonPath("$.products[0].name").value("Plano Premium"))
                .andExpect(jsonPath("$.products[0].price").value(39.90))
                .andExpect(jsonPath("$.products[0].description").doesNotExist());

        mockMvc.perform(post("/operations/checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cartId":"%s","paymentMethod":{"name":"Cartão de Crédito","card":{"holderName":"Maria Silva","number":"4111111111111234","expiry":"12/30","cvv":"123"}}}
                                """.formatted(cartId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DUPLICATE_PAYMENT"))
                .andExpect(jsonPath("$.frontendError.code").value("P-1003"));
    }

    @Test
    void declinedCardReturnsFrontendErrorContract() throws Exception {
        String preCheckoutBody = mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"products":[{"slug":"premium"}]}
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String cartId = objectMapper.readTree(preCheckoutBody).get("cartId").asText();

        mockMvc.perform(post("/operations/checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cartId":"%s","paymentMethod":{"name":"Cartão de Crédito","card":{"holderName":"Maria Silva","number":"4000000000000002","expiry":"12/30","cvv":"123"}}}
                                """.formatted(cartId)))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.displayType").value("BLOCK"))
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_DECLINED"))
                .andExpect(jsonPath("$.frontendError.code").value("P-1001"))
                .andExpect(jsonPath("$.frontendError.primaryButton.url").value("RETRY"));
    }

    @Test
    void pixCheckoutReturnsSimulatedPixKey() throws Exception {
        String preCheckoutBody = mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"products":[{"slug":"premium"}]}
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String cartId = objectMapper.readTree(preCheckoutBody).get("cartId").asText();

        mockMvc.perform(post("/operations/checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cartId":"%s","paymentMethod":{"name":"Pix"}}
                                """.formatted(cartId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APROVADO"))
                .andExpect(jsonPath("$.payment.method").value("Pix"))
                .andExpect(jsonPath("$.payment.lastDigits").value(matchesPattern("PIX-[0-9A-F]{8}")));
    }

    @Test
    void malformedJsonReturnsErrorContract() throws Exception {
        mockMvc.perform(post("/operations/checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cartId\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.displayType").value("BLOCK"))
                .andExpect(jsonPath("$.errorCode").value("INVALID_JSON"))
                .andExpect(jsonPath("$.frontendError.primaryButton.label").isString());
    }

    @Test
    void unsupportedMediaTypeReturnsErrorContract() throws Exception {
        mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("premium"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.frontendError.primaryButton.url").isString());
    }

    @Test
    void wrongHttpMethodReturnsErrorContract() throws Exception {
        mockMvc.perform(get("/operations/checkout"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.errorCode").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.frontendError.primaryButton.url").isString());
    }

    @Test
    void unknownRouteReturnsErrorContract() throws Exception {
        mockMvc.perform(post("/operations/unknown")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.frontendError.primaryButton.url").isString());
    }

    @Test
    void unavailablePaymentMethodIsIntervention() throws Exception {
        String preCheckoutBody = mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"products":[{"slug":"basico"}]}
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String cartId = objectMapper.readTree(preCheckoutBody).get("cartId").asText();

        mockMvc.perform(post("/operations/checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cartId":"%s","paymentMethod":{"name":"Boleto"}}
                                """.formatted(cartId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.displayType").value("INTERVENTION"))
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_METHOD_NOT_AVAILABLE"))
                .andExpect(jsonPath("$.cartId").value(cartId));
    }

    @Test
    void preCheckoutWithUnknownProductReturnsProductNotFound() throws Exception {
        mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"products":[{"slug":"premium"},{"slug":"ultra"}]}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.displayType").value("BLOCK"))
                .andExpect(jsonPath("$.errorCode").value("PRODUCT_NOT_FOUND"))
                .andExpect(jsonPath("$.frontendError.code").value("P-1005"));
    }

    @Test
    void preCheckoutWhenCatalogFailsReturnsServiceUnavailable() throws Exception {
        mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"products":[{"slug":"catalog-down"}]}
                                """))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.displayType").value("BLOCK"))
                .andExpect(jsonPath("$.errorCode").value("PRODUCT_CATALOG_UNAVAILABLE"))
                .andExpect(jsonPath("$.frontendError.code").value("P-1011"))
                .andExpect(jsonPath("$.frontendError.primaryButton.url").value("RETRY"));
    }

    @Test
    void debitCheckoutIsApproved() throws Exception {
        String preCheckoutBody = mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"products":[{"slug":"familia"}]}
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String cartId = objectMapper.readTree(preCheckoutBody).get("cartId").asText();

        mockMvc.perform(post("/operations/checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cartId":"%s","paymentMethod":{"name":"Cartão de Débito","card":{"holderName":"Maria Silva","number":"5555555555554444","expiry":"12/30","cvv":"123"}}}
                                """.formatted(cartId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APROVADO"))
                .andExpect(jsonPath("$.payment.method").value("Cartão de Débito"))
                .andExpect(jsonPath("$.payment.lastDigits").value("4444"))
                .andExpect(jsonPath("$.payment.amount").value(59.90));
    }

    @Test
    void preCheckoutWhenPaymentMethodsFailReturnsServiceUnavailable() throws Exception {
        MS_MEIOS_PAGAMENTO.unavailable(true);
        try {
            mockMvc.perform(post("/operations/pre-checkout")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"products":[{"slug":"premium"}]}
                                    """))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.displayType").value("BLOCK"))
                    .andExpect(jsonPath("$.errorCode").value("PAYMENT_METHODS_UNAVAILABLE"))
                    .andExpect(jsonPath("$.cartId").doesNotExist())
                    .andExpect(jsonPath("$.frontendError.code").value("P-1012"))
                    .andExpect(jsonPath("$.frontendError.primaryButton.url").value("RETRY"));
        } finally {
            MS_MEIOS_PAGAMENTO.unavailable(false);
        }
    }

    @Test
    void checkoutUsesMethodsRegisteredInCartEvenIfServiceBecomesUnavailable() throws Exception {
        String preCheckoutBody = mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"products":[{"slug":"premium"}]}
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String cartId = objectMapper.readTree(preCheckoutBody).get("cartId").asText();

        MS_MEIOS_PAGAMENTO.unavailable(true);
        try {
            mockMvc.perform(post("/operations/checkout")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"cartId":"%s","paymentMethod":{"name":"Pix"}}
                                    """.formatted(cartId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("APROVADO"))
                    .andExpect(jsonPath("$.payment.method").value("Pix"));
        } finally {
            MS_MEIOS_PAGAMENTO.unavailable(false);
        }
    }
}
