package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.messaging;

import com.elciocestari.checkoutbff.application.command.PaymentResultCommand;
import com.elciocestari.checkoutbff.application.ports.inbound.ReconcilePaymentUseCase;
import com.elciocestari.checkoutbff.application.result.ReconciliationOutcome;
import com.elciocestari.checkoutbff.domain.exceptions.CartNotFoundException;
import com.elciocestari.checkoutbff.infrastructure.config.MessagingConfiguration;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumes the payment results published by ms-payment and completes the carts that are waiting for them.
 * <p>
 * Failures: a message that can never be applied (invalid payload, unknown cart) is rejected without retry and goes
 * to the dead letter queue. Any other error (e.g. database down) is retried with backoff and, if it keeps failing,
 * also goes to the dead letter queue. Delivery is at least once; reconciliation is idempotent.
 */
@Component
class PaymentResultListener {
    private static final Logger log = LoggerFactory.getLogger(PaymentResultListener.class);

    private final ReconcilePaymentUseCase reconcilePayment;
    private final JsonMapper jsonMapper;

    PaymentResultListener(ReconcilePaymentUseCase reconcilePayment, JsonMapper jsonMapper) {
        this.reconcilePayment = reconcilePayment;
        this.jsonMapper = jsonMapper;
    }

    @RabbitListener(id = "payment-results", queues = MessagingConfiguration.QUEUE)
    void onPaymentResult(Message message) {
        PaymentResultMessage event = parse(message);
        ReconciliationOutcome outcome;
        try {
            outcome = reconcilePayment.execute(new PaymentResultCommand(
                    event.cartId(), event.idempotencyKey(), "APPROVED".equals(event.status())));
        } catch (CartNotFoundException exception) {
            throw new AmqpRejectAndDontRequeueException("Unknown cart " + event.cartId(), exception);
        }

        if (outcome == ReconciliationOutcome.CHARGED_WITHOUT_ATTEMPT) {
            log.error("Payment {} charged for cart {} with Idempotency-Key {}, but the cart does not hold that attempt:"
                    + " needs manual review (event {})", event.paymentId(), event.cartId(), event.idempotencyKey(),
                    event.eventId());
        } else {
            log.info("Payment result {} for cart {} with Idempotency-Key {}: {} (event {})",
                    event.status(), event.cartId(), event.idempotencyKey(), outcome, event.eventId());
        }
    }

    private PaymentResultMessage parse(Message message) {
        PaymentResultMessage event;
        try {
            event = jsonMapper.readValue(new String(message.getBody(), StandardCharsets.UTF_8),
                    PaymentResultMessage.class);
        } catch (JacksonException exception) {
            throw new AmqpRejectAndDontRequeueException("Invalid payment result payload", exception);
        }
        if (event.cartId() == null || event.idempotencyKey() == null
                || !("APPROVED".equals(event.status()) || "DECLINED".equals(event.status()))) {
            throw new AmqpRejectAndDontRequeueException("Incomplete payment result: " + event);
        }
        return event;
    }
}
