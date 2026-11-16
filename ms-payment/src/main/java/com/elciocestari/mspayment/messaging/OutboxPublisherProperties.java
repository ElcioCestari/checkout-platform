package com.elciocestari.mspayment.messaging;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param enabled        whether this instance sends the outbox to RabbitMQ (off in tests that do not need a broker)
 * @param interval       pause between two runs of the publisher
 * @param batchSize      events sent per run at most
 * @param confirmTimeout how long to wait for the broker to confirm one event
 */
@ConfigurationProperties("payment.outbox.publisher")
public record OutboxPublisherProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("500ms") Duration interval,
        @DefaultValue("50") int batchSize,
        @DefaultValue("5s") Duration confirmTimeout
) {
}
