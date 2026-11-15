package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.mspayment;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "clients.ms-payment")
public record MsPaymentClientProperties(String baseUrl, Duration connectTimeout, Duration readTimeout) {
}
