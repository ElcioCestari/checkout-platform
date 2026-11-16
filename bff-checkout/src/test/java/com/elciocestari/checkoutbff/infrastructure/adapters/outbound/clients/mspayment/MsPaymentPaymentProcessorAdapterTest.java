package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.mspayment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.elciocestari.checkoutbff.domain.exceptions.PaymentAttemptConflictException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentNotConfirmedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentServiceUnavailableException;
import com.elciocestari.checkoutbff.domain.models.PaymentCard;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentMethodType;
import com.elciocestari.checkoutbff.domain.models.PaymentOrder;
import com.elciocestari.checkoutbff.domain.models.PaymentResult;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * HTTP mapping of the adapter and how each failure is classified. Created without Spring, so the circuit breaker
 * annotation is inactive here.
 */
class MsPaymentPaymentProcessorAdapterTest {
    private static final String BASE_URL = "http://ms-payment";
    private static final UUID CART_ID = UUID.fromString("3f2a1b4c-0000-4000-8000-000000000001");
    private static final PaymentMethod CREDIT_CARD = new PaymentMethod("Cartão de Crédito", PaymentMethodType.CREDIT_CARD);
    private static final PaymentMethod PIX = new PaymentMethod("Pix", PaymentMethodType.PIX);
    private static final UUID KEY = UUID.fromString("7d0c0000-0000-4000-8000-0000000000aa");

    private MockRestServiceServer server;
    private MsPaymentPaymentProcessorAdapter adapter;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        adapter = new MsPaymentPaymentProcessorAdapter(builder.build());
    }

    @Test
    void sendsOrderAndMapsApprovedCardPayment() {
        server.expect(requestTo(BASE_URL + "/payments"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", KEY.toString()))
                .andExpect(content().json("""
                        {"cartId":"3f2a1b4c-0000-4000-8000-000000000001","amount":39.90,"currency":"BRL",
                         "method":{"name":"Cartão de Crédito","type":"CREDIT_CARD"},"card":{"lastDigits":"4242"}}
                        """, true))
                .andRespond(withSuccess(response("APPROVED", "\"4242\"", "null"), MediaType.APPLICATION_JSON));

        PaymentResult result = adapter.processPayment(cardOrder("4242"));

        assertEquals(new PaymentResult(true, "4242", Instant.parse("2026-11-15T12:00:00Z")), result);
        server.verify();
    }

    @Test
    void mapsDeclinedPaymentAsResultNotError() {
        server.expect(requestTo(BASE_URL + "/payments"))
                .andRespond(withSuccess(response("DECLINED", "\"0002\"", "null"), MediaType.APPLICATION_JSON));

        PaymentResult result = adapter.processPayment(cardOrder("0002"));

        assertFalse(result.approved());
    }

    @Test
    void mapsPixCodeToLastDigitsAndSendsNoCard() {
        server.expect(requestTo(BASE_URL + "/payments"))
                .andExpect(content().json("""
                        {"method":{"name":"Pix","type":"PIX"},"card":null}
                        """))
                .andRespond(withSuccess(response("APPROVED", "null", "\"PIX-ABC12345\""), MediaType.APPLICATION_JSON));

        PaymentResult result = adapter.processPayment(new PaymentOrder(CART_ID, PIX, new BigDecimal("39.90"), "BRL", null, KEY));

        assertTrue(result.approved());
        assertEquals("PIX-ABC12345", result.lastDigits());
    }

    @Test
    void connectionRefusedMeansPaymentWasNotProcessed() {
        server.expect(requestTo(BASE_URL + "/payments")).andRespond(request -> {
            throw new ConnectException("Connection refused");
        });

        var exception = assertThrows(PaymentServiceUnavailableException.class, () -> adapter.processPayment(cardOrder("4242")));
        assertEquals(CART_ID, exception.cartId());
    }

    @Test
    void connectTimeoutMeansPaymentWasNotProcessed() {
        server.expect(requestTo(BASE_URL + "/payments")).andRespond(request -> {
            throw new HttpConnectTimeoutException("HTTP connect timed out");
        });

        assertThrows(PaymentServiceUnavailableException.class, () -> adapter.processPayment(cardOrder("4242")));
    }

    @Test
    void rejectedRequestMeansPaymentWasNotProcessed() {
        server.expect(requestTo(BASE_URL + "/payments")).andRespond(withBadRequest());

        assertThrows(PaymentServiceUnavailableException.class, () -> adapter.processPayment(cardOrder("4242")));
    }

    @Test
    void replayedResultOfTheSameKeyIsMappedLikeTheOriginal() {
        server.expect(requestTo(BASE_URL + "/payments"))
                .andExpect(header("Idempotency-Key", KEY.toString()))
                .andRespond(withStatus(HttpStatus.OK)
                        .header("Idempotent-Replayed", "true")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(response("APPROVED", "\"4242\"", "null")));

        assertTrue(adapter.processPayment(cardOrder("4242")).approved());
    }

    @Test
    void attemptInProgressIsAConflictNotAFailureOfTheService() {
        server.expect(requestTo(BASE_URL + "/payments")).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\":\"PAYMENT_IN_PROGRESS\",\"message\":\"in progress\"}"));

        var exception = assertThrows(PaymentAttemptConflictException.class, () -> adapter.processPayment(cardOrder("4242")));
        assertEquals(PaymentAttemptConflictException.Reason.IN_PROGRESS, exception.reason());
        assertEquals(CART_ID, exception.cartId());
    }

    @Test
    void keyReusedWithDifferentDataIsAConflict() {
        server.expect(requestTo(BASE_URL + "/payments")).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\":\"IDEMPOTENCY_KEY_CONFLICT\",\"message\":\"conflict\"}"));

        var exception = assertThrows(PaymentAttemptConflictException.class, () -> adapter.processPayment(cardOrder("4242")));
        assertEquals(PaymentAttemptConflictException.Reason.DIFFERENT_PAYMENT_DATA, exception.reason());
    }

    @Test
    void readTimeoutMeansOutcomeIsUnknown() {
        server.expect(requestTo(BASE_URL + "/payments")).andRespond(request -> {
            throw new HttpTimeoutException("request timed out");
        });

        var exception = assertThrows(PaymentNotConfirmedException.class, () -> adapter.processPayment(cardOrder("4242")));
        assertEquals(CART_ID, exception.cartId());
    }

    @Test
    void serverErrorMeansOutcomeIsUnknown() {
        server.expect(requestTo(BASE_URL + "/payments")).andRespond(withServerError());

        assertThrows(PaymentNotConfirmedException.class, () -> adapter.processPayment(cardOrder("4242")));
    }

    @Test
    void emptyOrUnknownAnswerMeansOutcomeIsUnknown() {
        server.expect(requestTo(BASE_URL + "/payments")).andRespond(withStatus(HttpStatus.CREATED));
        assertThrows(PaymentNotConfirmedException.class, () -> adapter.processPayment(cardOrder("4242")));

        server.reset();
        server.expect(requestTo(BASE_URL + "/payments"))
                .andRespond(withSuccess(response("PENDING", "null", "null"), MediaType.APPLICATION_JSON));
        assertThrows(PaymentNotConfirmedException.class, () -> adapter.processPayment(cardOrder("4242")));
    }

    private static PaymentOrder cardOrder(String lastDigits) {
        return new PaymentOrder(CART_ID, CREDIT_CARD, new BigDecimal("39.90"), "BRL",
                new PaymentCard("Ana Souza", lastDigits, YearMonth.of(2030, 12)), KEY);
    }

    private static String response(String status, String lastDigits, String pixCode) {
        return """
                {"paymentId":"9b1c0000-0000-4000-8000-000000000009","cartId":"%s","status":"%s","method":"x",
                 "amount":39.90,"currency":"BRL","lastDigits":%s,"pixCode":%s,"processedAt":"2026-11-15T12:00:00Z"}
                """.formatted(CART_ID, status, lastDigits, pixCode);
    }
}
