package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest;

import com.elciocestari.checkoutbff.domain.exceptions.CartNotFoundException;
import com.elciocestari.checkoutbff.domain.exceptions.DuplicatePaymentException;
import com.elciocestari.checkoutbff.domain.exceptions.InvalidCardException;
import com.elciocestari.checkoutbff.domain.exceptions.InvalidCheckoutException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentDeclinedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentMethodNotAvailableException;
import com.elciocestari.checkoutbff.domain.exceptions.ProductNotFoundException;
import com.elciocestari.checkoutbff.domain.models.FrontendError;
import com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto.ErrorResponse;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(PaymentDeclinedException.class)
    public ResponseEntity<ErrorResponse> handlePaymentDeclined(PaymentDeclinedException exception) {
        return error(
                HttpStatus.PAYMENT_REQUIRED,
                "BLOCK",
                "PAYMENT_DECLINED",
                exception.cartId(),
                "P-1001",
                "Pagamento não aprovado",
                "Não foi possível concluir o pagamento. Tente novamente ou escolha outro meio.",
                "Tentar novamente",
                "RETRY",
                "Trocar meio de pagamento",
                "/checkout/pagamento"
        );
    }

    @ExceptionHandler(CartNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleCartNotFound(CartNotFoundException exception) {
        return error(
                HttpStatus.NOT_FOUND, "BLOCK", "CART_NOT_FOUND", exception.cartId(),
                "P-1002", "Carrinho não encontrado", "O carrinho informado não existe ou expirou.",
                "Voltar ao checkout", "/checkout", null, null
        );
    }

    @ExceptionHandler(DuplicatePaymentException.class)
    public ResponseEntity<ErrorResponse> handleDuplicatePayment(DuplicatePaymentException exception) {
        return error(
                HttpStatus.CONFLICT, "BLOCK", "DUPLICATE_PAYMENT", exception.cartId(),
                "P-1003", "Pagamento já processado", "Este carrinho já está sendo processado ou foi aprovado.",
                "Voltar ao checkout", "/checkout", null, null
        );
    }

    @ExceptionHandler(PaymentMethodNotAvailableException.class)
    public ResponseEntity<ErrorResponse> handlePaymentMethodUnavailable(
            PaymentMethodNotAvailableException exception
    ) {
        return error(
                HttpStatus.BAD_REQUEST, "BLOCK", "PAYMENT_METHOD_NOT_AVAILABLE", exception.cartId(),
                "P-1004", "Meio de pagamento indisponível", "Escolha um dos meios de pagamento disponíveis.",
                "Trocar meio de pagamento", "/checkout/pagamento", null, null
        );
    }

    @ExceptionHandler(InvalidCardException.class)
    public ResponseEntity<ErrorResponse> handleInvalidCard(InvalidCardException exception) {
        return error(
                HttpStatus.UNPROCESSABLE_CONTENT, "INTERVENTION", "INVALID_CARD", exception.cartId(),
                "P-1006", "Dados de pagamento inválidos", "Revise os dados do cartão e tente novamente.",
                "Revisar dados", "/checkout/pagamento", "Trocar meio de pagamento", "/checkout/pagamento"
        );
    }

    @ExceptionHandler(ProductNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleProductNotFound(ProductNotFoundException exception) {
        return error(
                HttpStatus.NOT_FOUND, "BLOCK", "PRODUCT_NOT_FOUND", null,
                "P-1005", "Produto não encontrado", "Um ou mais produtos não estão disponíveis.",
                "Voltar ao catálogo", "/planos", null, null
        );
    }

    @ExceptionHandler({InvalidCheckoutException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<ErrorResponse> handleInvalidRequest(Exception exception) {
        return error(
                HttpStatus.BAD_REQUEST, "BLOCK", "INVALID_REQUEST", null,
                "P-1000", "Solicitação inválida", "Verifique os dados informados e tente novamente.",
                "Tentar novamente", "RETRY", null, null
        );
    }

    private ResponseEntity<ErrorResponse> error(
            HttpStatus status,
            String displayType,
            String errorCode,
            UUID cartId,
            String frontendCode,
            String title,
            String description,
            String primaryLabel,
            String primaryUrl,
            String secondaryLabel,
            String secondaryUrl
    ) {
        FrontendError.Button primary = new FrontendError.Button(primaryLabel, primaryUrl);
        FrontendError.Button secondary = secondaryLabel == null
                ? null
                : new FrontendError.Button(secondaryLabel, secondaryUrl);
        return ResponseEntity.status(status).body(new ErrorResponse(
                displayType,
                errorCode,
                cartId,
                new FrontendError(frontendCode, title, description, primary, secondary)
        ));
    }
}
