package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest;

import com.elciocestari.checkoutbff.domain.exceptions.CartNotFoundException;
import com.elciocestari.checkoutbff.domain.exceptions.DuplicatePaymentException;
import com.elciocestari.checkoutbff.domain.exceptions.InvalidCardException;
import com.elciocestari.checkoutbff.domain.exceptions.InvalidCheckoutException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentDeclinedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentMethodNotAvailableException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentMethodsUnavailableException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentNotConfirmedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentServiceUnavailableException;
import com.elciocestari.checkoutbff.domain.exceptions.ProductCatalogUnavailableException;
import com.elciocestari.checkoutbff.domain.exceptions.ProductNotFoundException;
import com.elciocestari.checkoutbff.domain.models.FrontendError;
import com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto.ErrorResponse;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Translates every error into the stable frontend error contract.
 * <p>
 * {@code BLOCK} is used when the user cannot fix the problem in the current screen;
 * {@code INTERVENTION} when the user can recover by changing the submitted data.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final String BLOCK = "BLOCK";
    private static final String INTERVENTION = "INTERVENTION";

    @ExceptionHandler(PaymentDeclinedException.class)
    public ResponseEntity<ErrorResponse> handlePaymentDeclined(PaymentDeclinedException exception) {
        return error(
                HttpStatus.PAYMENT_REQUIRED, BLOCK, "PAYMENT_DECLINED", exception.cartId(),
                "P-1001", "Pagamento não aprovado",
                "Não foi possível concluir o pagamento. Tente novamente ou escolha outro meio.",
                button("Tentar novamente", "RETRY"),
                button("Trocar meio de pagamento", "/checkout/pagamento")
        );
    }

    @ExceptionHandler(CartNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleCartNotFound(CartNotFoundException exception) {
        return error(
                HttpStatus.NOT_FOUND, BLOCK, "CART_NOT_FOUND", exception.cartId(),
                "P-1002", "Carrinho não encontrado", "O carrinho informado não existe ou expirou.",
                button("Voltar ao checkout", "/checkout"), null
        );
    }

    @ExceptionHandler(DuplicatePaymentException.class)
    public ResponseEntity<ErrorResponse> handleDuplicatePayment(DuplicatePaymentException exception) {
        return error(
                HttpStatus.CONFLICT, BLOCK, "DUPLICATE_PAYMENT", exception.cartId(),
                "P-1003", "Pagamento já processado", "Este carrinho já está sendo processado ou foi aprovado.",
                button("Voltar ao checkout", "/checkout"), null
        );
    }

    @ExceptionHandler(PaymentMethodNotAvailableException.class)
    public ResponseEntity<ErrorResponse> handlePaymentMethodUnavailable(
            PaymentMethodNotAvailableException exception
    ) {
        return error(
                HttpStatus.UNPROCESSABLE_CONTENT, INTERVENTION, "PAYMENT_METHOD_NOT_AVAILABLE", exception.cartId(),
                "P-1004", "Meio de pagamento indisponível", "Escolha um dos meios de pagamento disponíveis.",
                button("Trocar meio de pagamento", "/checkout/pagamento"), null
        );
    }

    @ExceptionHandler(ProductNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleProductNotFound(ProductNotFoundException exception) {
        return error(
                HttpStatus.NOT_FOUND, BLOCK, "PRODUCT_NOT_FOUND", null,
                "P-1005", "Produto não encontrado", "Um ou mais produtos não estão disponíveis.",
                button("Voltar ao catálogo", "/planos"), null
        );
    }

    @ExceptionHandler(ProductCatalogUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleProductCatalogUnavailable(ProductCatalogUnavailableException exception) {
        log.error("Product catalog unavailable", exception);
        return error(
                HttpStatus.SERVICE_UNAVAILABLE, BLOCK, "PRODUCT_CATALOG_UNAVAILABLE", null,
                "P-1011", "Catálogo indisponível",
                "Não foi possível carregar os produtos agora. Tente novamente em instantes.",
                button("Tentar novamente", "RETRY"), null
        );
    }

    @ExceptionHandler(PaymentMethodsUnavailableException.class)
    public ResponseEntity<ErrorResponse> handlePaymentMethodsUnavailable(PaymentMethodsUnavailableException exception) {
        log.error("Payment methods unavailable", exception);
        return error(
                HttpStatus.SERVICE_UNAVAILABLE, BLOCK, "PAYMENT_METHODS_UNAVAILABLE", null,
                "P-1012", "Meios de pagamento indisponíveis",
                "Não foi possível carregar os meios de pagamento agora. Tente novamente em instantes.",
                button("Tentar novamente", "RETRY"), null
        );
    }

    @ExceptionHandler(PaymentServiceUnavailableException.class)
    public ResponseEntity<ErrorResponse> handlePaymentServiceUnavailable(PaymentServiceUnavailableException exception) {
        log.error("Payment service unavailable, payment not processed", exception);
        return error(
                HttpStatus.SERVICE_UNAVAILABLE, BLOCK, "PAYMENT_SERVICE_UNAVAILABLE", exception.cartId(),
                "P-1014", "Pagamento indisponível",
                "Não foi possível processar o pagamento agora e nenhuma cobrança foi feita. Tente novamente em instantes.",
                button("Tentar novamente", "RETRY"), null
        );
    }

    @ExceptionHandler(PaymentNotConfirmedException.class)
    public ResponseEntity<ErrorResponse> handlePaymentNotConfirmed(PaymentNotConfirmedException exception) {
        log.error("Payment outcome not confirmed, cart kept in PROCESSING", exception);
        return error(
                HttpStatus.SERVICE_UNAVAILABLE, BLOCK, "PAYMENT_NOT_CONFIRMED", exception.cartId(),
                "P-1015", "Pagamento não confirmado",
                "Não conseguimos confirmar o seu pagamento. Para evitar cobrança em duplicidade, não tente pagar novamente agora.",
                button("Voltar ao checkout", "/checkout"), null
        );
    }

    @ExceptionHandler(RequestNotPermitted.class)
    public ResponseEntity<ErrorResponse> handleRateLimitExceeded(RequestNotPermitted exception) {
        return error(
                HttpStatus.TOO_MANY_REQUESTS, BLOCK, "TOO_MANY_REQUESTS", null,
                "P-1013", "Muitas tentativas", "Você fez muitas tentativas em pouco tempo. Aguarde e tente novamente.",
                button("Tentar novamente", "RETRY"), null
        );
    }

    @ExceptionHandler(InvalidCardException.class)
    public ResponseEntity<ErrorResponse> handleInvalidCard(InvalidCardException exception) {
        return error(
                HttpStatus.UNPROCESSABLE_CONTENT, INTERVENTION, "INVALID_CARD", exception.cartId(),
                "P-1006", "Dados de pagamento inválidos", "Revise os dados do cartão e tente novamente.",
                button("Revisar dados", "/checkout/pagamento"),
                button("Trocar meio de pagamento", "/checkout/pagamento")
        );
    }

    @ExceptionHandler(InvalidCheckoutException.class)
    public ResponseEntity<ErrorResponse> handleInvalidRequest(InvalidCheckoutException exception) {
        return error(
                HttpStatus.BAD_REQUEST, BLOCK, "INVALID_REQUEST", null,
                "P-1000", "Solicitação inválida", "Verifique os dados informados e tente novamente.",
                button("Tentar novamente", "RETRY"), null
        );
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException exception) {
        return error(
                HttpStatus.BAD_REQUEST, BLOCK, "INVALID_JSON", null,
                "P-1007", "Solicitação inválida", "Não foi possível interpretar os dados enviados.",
                button("Tentar novamente", "RETRY"), null
        );
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException exception) {
        return error(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE, BLOCK, "UNSUPPORTED_MEDIA_TYPE", null,
                "P-1008", "Solicitação inválida", "Formato de conteúdo não suportado. Envie application/json.",
                button("Tentar novamente", "RETRY"), null
        );
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethodNotAllowed(HttpRequestMethodNotSupportedException exception) {
        return error(
                HttpStatus.METHOD_NOT_ALLOWED, BLOCK, "METHOD_NOT_ALLOWED", null,
                "P-1009", "Operação não suportada", "A operação solicitada não está disponível.",
                button("Voltar ao checkout", "/checkout"), null
        );
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoResource(NoResourceFoundException exception) {
        return error(
                HttpStatus.NOT_FOUND, BLOCK, "RESOURCE_NOT_FOUND", null,
                "P-1010", "Recurso não encontrado", "O recurso solicitado não existe.",
                button("Voltar ao checkout", "/checkout"), null
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception exception) {
        log.error("Unexpected error while processing request", exception);
        return error(
                HttpStatus.INTERNAL_SERVER_ERROR, BLOCK, "UNEXPECTED_ERROR", null,
                "P-1999", "Algo deu errado", "Não foi possível concluir a operação. Tente novamente em instantes.",
                button("Tentar novamente", "RETRY"), null
        );
    }

    private static FrontendError.Button button(String label, String url) {
        return new FrontendError.Button(label, url);
    }

    private static ResponseEntity<ErrorResponse> error(
            HttpStatus status,
            String displayType,
            String errorCode,
            UUID cartId,
            String frontendCode,
            String title,
            String description,
            FrontendError.Button primaryButton,
            FrontendError.Button secondaryButton
    ) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorResponse(
                        displayType,
                        errorCode,
                        cartId,
                        new FrontendError(frontendCode, title, description, primaryButton, secondaryButton)
                ));
    }
}
