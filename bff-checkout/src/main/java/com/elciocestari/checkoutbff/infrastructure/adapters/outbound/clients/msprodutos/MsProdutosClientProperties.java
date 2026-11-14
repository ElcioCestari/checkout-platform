package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msprodutos;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "clients.ms-produtos")
public record MsProdutosClientProperties(String baseUrl, Duration connectTimeout, Duration readTimeout) {
}
