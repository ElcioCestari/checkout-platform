package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msmeiospagamento;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "clients.ms-meios-pagamento")
public record MsMeiosPagamentoClientProperties(String baseUrl, Duration connectTimeout, Duration readTimeout) {
}
