package com.elciocestari.mspayment.controller;

import com.elciocestari.mspayment.dto.PaymentRequest;
import com.elciocestari.mspayment.dto.PaymentResponse;
import com.elciocestari.mspayment.entity.PaymentMethodType;
import com.elciocestari.mspayment.exception.InvalidPaymentRequestException;
import com.elciocestari.mspayment.service.PaymentCommand;
import com.elciocestari.mspayment.service.PaymentOutcome;
import com.elciocestari.mspayment.service.PaymentService;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/payments")
public class PaymentController {
    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    /**
     * Processes a payment idempotently. The {@code Idempotency-Key} header (UUID) identifies the attempt.
     * <ul>
     *   <li>201: first request with this key, processed now (approved or declined: see {@code status});</li>
     *   <li>200 + {@code Idempotent-Replayed: true}: the key was already processed; the original result is
     *   returned and the gateway is not called again;</li>
     *   <li>409 {@code PAYMENT_IN_PROGRESS}: the key is still being processed by another request;</li>
     *   <li>409 {@code IDEMPOTENCY_KEY_CONFLICT}: the key was used for a different payment.</li>
     * </ul>
     */
    @PostMapping
    public ResponseEntity<PaymentResponse> process(
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestBody PaymentRequest request
    ) {
        UUID key = parseIdempotencyKey(idempotencyKey);
        if (request == null) {
            throw new InvalidPaymentRequestException("Request body is required");
        }
        PaymentOutcome outcome = paymentService.process(key, new PaymentCommand(
                parseCartId(request.cartId()),
                request.method() == null ? null : request.method().name(),
                request.method() == null ? null : parseType(request.method().type()),
                request.amount(),
                request.currency(),
                request.card() == null ? null : request.card().lastDigits()
        ));
        if (outcome.replayed()) {
            return ResponseEntity.ok()
                    .header(IDEMPOTENT_REPLAYED, "true")
                    .body(PaymentResponse.from(outcome.payment()));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(PaymentResponse.from(outcome.payment()));
    }

    private static UUID parseIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new InvalidPaymentRequestException(IDEMPOTENCY_KEY + " header is required");
        }
        try {
            return UUID.fromString(idempotencyKey.trim());
        } catch (IllegalArgumentException exception) {
            throw new InvalidPaymentRequestException(IDEMPOTENCY_KEY + " must be a UUID");
        }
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
