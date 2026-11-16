package com.elciocestari.mspayment.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends the pending events of the outbox to RabbitMQ, oldest first, and marks each one as published only after the
 * broker confirms it (publisher confirms) and routed it to at least one queue ({@code mandatory}). An event that is
 * not confirmed stays pending and is sent again on the next run, so delivery is at least once: consumers must be
 * idempotent.
 * <p>
 * If the broker is down, nothing is lost: payments keep being accepted and their events wait in the table.
 */
@Component
@ConditionalOnBooleanProperty(name = "payment.outbox.publisher.enabled", matchIfMissing = true)
public class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final PaymentOutbox outbox;
    private final RabbitTemplate rabbitTemplate;
    private final TransactionTemplate transaction;
    private final OutboxPublisherProperties properties;
    private final Clock clock;
    private volatile boolean failing;

    OutboxPublisher(PaymentOutbox outbox, RabbitTemplate rabbitTemplate, PlatformTransactionManager transactionManager,
                    OutboxPublisherProperties properties, Clock clock) {
        this.outbox = outbox;
        this.rabbitTemplate = rabbitTemplate;
        this.transaction = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${payment.outbox.publisher.interval:500ms}")
    void run() {
        try {
            publishPending();
        } catch (RuntimeException exception) {
            failed(exception); // e.g. the database is down
        }
    }

    /**
     * Publishes one batch in one transaction: the rows stay locked while they are sent, and the confirmed events are
     * marked published when it commits. Stops at the first event that is not confirmed (broker down, not routed,
     * rejected), keeping that one and the following ones pending, in order, for the next run.
     *
     * @return how many events were published
     */
    public int publishPending() {
        Integer published = transaction.execute(status -> {
            int count = 0;
            for (PaymentOutbox.PendingEvent event : outbox.lockPending(properties.batchSize())) {
                try {
                    send(event);
                } catch (RuntimeException exception) {
                    failed(exception);
                    return count;
                }
                outbox.markPublished(event.eventId(), clock.instant());
                count++;
            }
            recovered();
            return count;
        });
        return published == null ? 0 : published;
    }

    // logged once per outage instead of on every run
    private void failed(RuntimeException exception) {
        if (!failing) {
            failing = true;
            log.warn("Outbox publisher cannot publish, events stay pending: {}", exception.toString());
        }
    }

    private void recovered() {
        if (failing) {
            failing = false;
            log.info("Outbox publisher recovered");
        }
    }

    private void send(PaymentOutbox.PendingEvent event) {
        Message message = MessageBuilder.withBody(event.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding(StandardCharsets.UTF_8.name())
                .setMessageId(event.eventId().toString())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build();
        CorrelationData correlation = new CorrelationData(event.eventId().toString());
        rabbitTemplate.send(MessagingConfiguration.EXCHANGE, event.routingKey(), message, correlation);

        CorrelationData.Confirm confirm;
        try {
            confirm = correlation.getFuture().get(properties.confirmTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted waiting for confirm of event " + event.eventId(), exception);
        } catch (Exception exception) {
            throw new IllegalStateException("No confirm for event " + event.eventId(), exception);
        }
        if (!confirm.ack()) {
            throw new IllegalStateException("Broker rejected event " + event.eventId() + ": " + confirm.reason());
        }
        // set before the confirm completes when the broker could not route the message to any queue
        if (correlation.getReturned() != null) {
            throw new IllegalStateException("Event " + event.eventId() + " was not routed to any queue ("
                    + event.routingKey() + ")");
        }
        log.info("Published event {} ({})", event.eventId(), event.routingKey());
    }
}
