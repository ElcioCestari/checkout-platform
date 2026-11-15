package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msmeiospagamento;

import com.elciocestari.checkoutbff.domain.exceptions.PaymentMethodsUnavailableException;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentMethodType;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentMethodsPort;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Outbound adapter that fetches the accepted payment methods from ms-meios-pagamento over HTTP,
 * protected by the {@code ms-meios-pagamento} circuit breaker (configured in {@code application.yaml}).
 * <p>
 * Any failure (connection, timeout, 4xx/5xx, empty body) means the payment methods are unavailable and
 * counts as a failure for the circuit breaker. Methods whose type the BFF does not know how to process
 * are not offered and are only logged.
 */
public class MsMeiosPagamentoPaymentMethodsAdapter implements PaymentMethodsPort {
    private static final Logger log = LoggerFactory.getLogger(MsMeiosPagamentoPaymentMethodsAdapter.class);
    private static final ParameterizedTypeReference<List<MsMeiosPagamentoPaymentMethodResponse>> RESPONSE_TYPE =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient restClient;

    public MsMeiosPagamentoPaymentMethodsAdapter(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    @CircuitBreaker(name = "ms-meios-pagamento", fallbackMethod = "circuitOpen")
    public List<PaymentMethod> findAvailable() {
        List<MsMeiosPagamentoPaymentMethodResponse> response;
        try {
            response = restClient.get()
                    .uri("/payment-methods")
                    .retrieve()
                    .body(RESPONSE_TYPE);
        } catch (RestClientException exception) {
            throw new PaymentMethodsUnavailableException(exception);
        }
        // Payment method invariants are enforced by ms-meios-pagamento; here we only guard against an empty body.
        if (response == null) {
            throw new PaymentMethodsUnavailableException(
                    new IllegalStateException("Empty payment methods payload from ms-meios-pagamento")
            );
        }
        return response.stream()
                .filter(Objects::nonNull)
                .map(MsMeiosPagamentoPaymentMethodsAdapter::toDomain)
                .flatMap(Optional::stream)
                .toList();
    }

    /**
     * Called only while the circuit is OPEN (the call did not reach ms-meios-pagamento). Returns no data:
     * it just reports the payment methods as unavailable, like any other failure.
     */
    private List<PaymentMethod> circuitOpen(CallNotPermittedException exception) {
        throw new PaymentMethodsUnavailableException(exception);
    }

    private static Optional<PaymentMethod> toDomain(MsMeiosPagamentoPaymentMethodResponse response) {
        Optional<PaymentMethodType> type = Arrays.stream(PaymentMethodType.values())
                .filter(known -> known.name().equals(response.type()))
                .findFirst();
        if (type.isEmpty()) {
            log.warn("Ignoring payment method '{}' with unsupported type '{}'", response.name(), response.type());
            return Optional.empty();
        }
        return Optional.of(new PaymentMethod(response.name(), type.get()));
    }
}
