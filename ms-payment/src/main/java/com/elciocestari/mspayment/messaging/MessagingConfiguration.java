package com.elciocestari.mspayment.messaging;

import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * RabbitMQ topology owned by ms-payment: only the exchange where payment results are published. Queues and bindings
 * belong to each consumer. Declared when the first connection to the broker is opened, not at startup: the service
 * starts and accepts payments without the broker, and the outbox keeps the events until it is back.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(OutboxPublisherProperties.class)
public class MessagingConfiguration {
    public static final String EXCHANGE = "payments";

    @Bean
    TopicExchange paymentsExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE).durable(true).build();
    }
}
