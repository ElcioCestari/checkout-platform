package com.elciocestari.checkoutbff;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class CheckoutBffApplicationTests {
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
}
