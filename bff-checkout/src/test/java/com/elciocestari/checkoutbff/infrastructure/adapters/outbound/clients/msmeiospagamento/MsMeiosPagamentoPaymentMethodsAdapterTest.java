package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msmeiospagamento;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.elciocestari.checkoutbff.domain.exceptions.PaymentMethodsUnavailableException;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentMethodType;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * HTTP mapping of the adapter. Created without Spring, so the circuit breaker annotation is inactive here;
 * the circuit breaker is tested through the Spring proxy in {@code CircuitBreakerIntegrationTest}.
 */
class MsMeiosPagamentoPaymentMethodsAdapterTest {
    private static final String BASE_URL = "http://ms-meios-pagamento";
    private static final String PAYMENT_METHODS_JSON = """
            [{"name":"Cartão de Crédito","type":"CREDIT_CARD"},
             {"name":"Cartão de Débito","type":"DEBIT_CARD"},
             {"name":"Pix","type":"PIX"}]
            """;

    private MockRestServiceServer server;
    private MsMeiosPagamentoPaymentMethodsAdapter adapter;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        adapter = new MsMeiosPagamentoPaymentMethodsAdapter(builder.build());
    }

    @Test
    void mapsPaymentMethodsReturnedByMsMeiosPagamento() {
        server.expect(requestTo(BASE_URL + "/payment-methods"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(PAYMENT_METHODS_JSON, MediaType.APPLICATION_JSON));

        List<PaymentMethod> paymentMethods = adapter.findAvailable();

        assertEquals(List.of(
                new PaymentMethod("Cartão de Crédito", PaymentMethodType.CREDIT_CARD),
                new PaymentMethod("Cartão de Débito", PaymentMethodType.DEBIT_CARD),
                new PaymentMethod("Pix", PaymentMethodType.PIX)
        ), paymentMethods);
        server.verify();
    }

    @Test
    void ignoresPaymentMethodsWithUnsupportedType() {
        server.expect(requestTo(BASE_URL + "/payment-methods"))
                .andRespond(withSuccess("""
                        [{"name":"Boleto","type":"BANK_SLIP"},{"name":"Pix","type":"PIX"}]
                        """, MediaType.APPLICATION_JSON));

        assertEquals(List.of(new PaymentMethod("Pix", PaymentMethodType.PIX)), adapter.findAvailable());
    }

    @Test
    void returnsEmptyListWhenServiceOffersNoMethods() {
        server.expect(requestTo(BASE_URL + "/payment-methods"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertEquals(List.of(), adapter.findAvailable());
    }

    @Test
    void throwsUnavailableOnServerError() {
        server.expect(requestTo(BASE_URL + "/payment-methods")).andRespond(withServerError());

        assertThrows(PaymentMethodsUnavailableException.class, () -> adapter.findAvailable());
    }

    @Test
    void throwsUnavailableOnClientError() {
        server.expect(requestTo(BASE_URL + "/payment-methods")).andRespond(withResourceNotFound());

        assertThrows(PaymentMethodsUnavailableException.class, () -> adapter.findAvailable());
    }

    @Test
    void throwsUnavailableOnConnectionFailure() {
        server.expect(requestTo(BASE_URL + "/payment-methods")).andRespond(request -> {
            throw new IOException("Connection refused");
        });

        assertThrows(PaymentMethodsUnavailableException.class, () -> adapter.findAvailable());
    }

    @Test
    void throwsUnavailableOnEmptyPayload() {
        server.expect(requestTo(BASE_URL + "/payment-methods")).andRespond(withSuccess());

        assertThrows(PaymentMethodsUnavailableException.class, () -> adapter.findAvailable());
    }
}
