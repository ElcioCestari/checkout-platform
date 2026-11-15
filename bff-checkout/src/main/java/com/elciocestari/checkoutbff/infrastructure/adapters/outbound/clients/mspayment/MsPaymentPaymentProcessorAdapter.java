package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.mspayment;

import com.elciocestari.checkoutbff.domain.exceptions.PaymentNotConfirmedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentServiceUnavailableException;
import com.elciocestari.checkoutbff.domain.models.PaymentOrder;
import com.elciocestari.checkoutbff.domain.models.PaymentResult;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentProcessorPort;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Outbound adapter that delegates the payment to ms-payment over HTTP, protected by the {@code ms-payment}
 * circuit breaker (configured in {@code application.yaml}).
 * <p>
 * Failures are split by what they say about the charge:
 * <ul>
 *   <li>{@link PaymentServiceUnavailableException}: the payment was certainly not processed (connection refused,
 *   unknown host, connect timeout, circuit open, 4xx rejection). The cart can be released.</li>
 *   <li>{@link PaymentNotConfirmedException}: the request may have been processed (read timeout, connection lost
 *   after sending, 5xx, empty or unknown answer). The cart must stay PROCESSING to avoid a second charge.</li>
 * </ul>
 */
public class MsPaymentPaymentProcessorAdapter implements PaymentProcessorPort {
    private final RestClient restClient;

    public MsPaymentPaymentProcessorAdapter(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    @CircuitBreaker(name = "ms-payment", fallbackMethod = "circuitOpen")
    public PaymentResult processPayment(PaymentOrder order) {
        MsPaymentPaymentResponse response;
        try {
            response = restClient.post()
                    .uri("/payments")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(MsPaymentPaymentRequest.from(order))
                    .retrieve()
                    .body(MsPaymentPaymentResponse.class);
        } catch (HttpClientErrorException rejected) {
            throw new PaymentServiceUnavailableException(order.cartId(), rejected);
        } catch (ResourceAccessException exception) {
            if (requestNeverReachedService(exception)) {
                throw new PaymentServiceUnavailableException(order.cartId(), exception);
            }
            throw new PaymentNotConfirmedException(order.cartId(), exception);
        } catch (RestClientException exception) {
            throw new PaymentNotConfirmedException(order.cartId(), exception);
        }
        if (response == null || response.status() == null) {
            throw new PaymentNotConfirmedException(
                    order.cartId(), new IllegalStateException("Empty payment response from ms-payment")
            );
        }
        return switch (response.status()) {
            case "APPROVED" -> new PaymentResult(
                    true, response.pixCode() != null ? response.pixCode() : response.lastDigits(), response.processedAt()
            );
            case "DECLINED" -> new PaymentResult(false, null, response.processedAt());
            default -> throw new PaymentNotConfirmedException(
                    order.cartId(), new IllegalStateException("Unknown payment status: " + response.status())
            );
        };
    }

    /**
     * Called only while the circuit is OPEN: the call did not leave the BFF, so nothing was charged.
     */
    private PaymentResult circuitOpen(PaymentOrder order, CallNotPermittedException exception) {
        throw new PaymentServiceUnavailableException(order.cartId(), exception);
    }

    private static boolean requestNeverReachedService(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException
                    || cause instanceof HttpConnectTimeoutException
                    || cause instanceof UnknownHostException
                    || cause instanceof NoRouteToHostException) {
                return true;
            }
        }
        return false;
    }
}
