package com.elciocestari.checkoutbff.infrastructure.config;

import java.util.List;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.amqp.autoconfigure.RabbitListenerRetrySettingsCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ topology of the payment results consumed by the BFF. The exchange belongs to ms-payment and is declared
 * here too (same arguments, so declaring it twice is harmless) because the binding needs it. The queues belong to
 * the BFF. Declared when the first connection to the broker is opened: the BFF starts and serves checkouts without
 * the broker, and the listener connects (and catches up) when it is available.
 * <pre>
 * payments (topic) --payment.*--> bff.payment-results --rejected--> bff.payment-results.dlx --> bff.payment-results.dlq
 * </pre>
 */
@Configuration
public class MessagingConfiguration {
    public static final String EXCHANGE = "payments";
    public static final String QUEUE = "bff.payment-results";
    public static final String DEAD_LETTER_EXCHANGE = "bff.payment-results.dlx";
    public static final String DEAD_LETTER_QUEUE = "bff.payment-results.dlq";

    @Bean
    Declarables paymentResultsTopology() {
        TopicExchange payments = ExchangeBuilder.topicExchange(EXCHANGE).durable(true).build();
        DirectExchange deadLetterExchange = ExchangeBuilder.directExchange(DEAD_LETTER_EXCHANGE).durable(true).build();
        Queue queue = QueueBuilder.durable(QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(DEAD_LETTER_QUEUE)
                .build();
        Queue deadLetterQueue = QueueBuilder.durable(DEAD_LETTER_QUEUE).build();
        return new Declarables(
                payments, deadLetterExchange, queue, deadLetterQueue,
                BindingBuilder.bind(queue).to(payments).with("payment.*"),
                BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange).with(DEAD_LETTER_QUEUE)
        );
    }

    /** A message rejected on purpose (it can never be applied) goes to the dead letter queue without retries. */
    @Bean
    RabbitListenerRetrySettingsCustomizer doNotRetryRejectedMessages() {
        return settings -> settings.setExceptionPredicate(exception -> !causedByRejection(exception));
    }

    private static boolean causedByRejection(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof AmqpRejectAndDontRequeueException) {
                return true;
            }
        }
        return false;
    }
}
