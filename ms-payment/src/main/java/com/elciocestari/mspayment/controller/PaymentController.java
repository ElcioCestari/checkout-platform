package com.elciocestari.mspayment.controller;

import com.elciocestari.mspayment.dto.PaymentRequest;
import com.elciocestari.mspayment.dto.PaymentResponse;
import com.elciocestari.mspayment.entity.PaymentMethodType;
import com.elciocestari.mspayment.exception.InvalidPaymentRequestException;
import com.elciocestari.mspayment.service.PaymentCommand;
import com.elciocestari.mspayment.service.PaymentService;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/payments")
public class PaymentController {
    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    /**
     * Processes a payment. Answers 201 for both approved and declined payments: the attempt was processed and
     * recorded, and {@code status} carries the result.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentResponse process(@RequestBody PaymentRequest request) {
        if (request == null) {
            throw new InvalidPaymentRequestException("Request body is required");
        }
        return PaymentResponse.from(paymentService.process(new PaymentCommand(
                parseCartId(request.cartId()),
                request.method() == null ? null : request.method().name(),
                request.method() == null ? null : parseType(request.method().type()),
                request.amount(),
                request.currency(),
                request.card() == null ? null : request.card().lastDigits()
        )));
    }

    private static UUID parseCartId(String cartId) {
        if (cartId == null) {
            return null;
        }
        try {
            return UUID.fromString(cartId);
        } catch (IllegalArgumentException exception) {
            throw new InvalidPaymentRequestException("cartId must be a UUID");
        }
    }

    private static PaymentMethodType parseType(String type) {
        if (type == null) {
            return null;
        }
        return Arrays.stream(PaymentMethodType.values())
                .filter(known -> known.name().equals(type))
                .findFirst()
                .orElseThrow(() -> new InvalidPaymentRequestException("Unsupported method.type: " + type));
    }
}
