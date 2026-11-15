package com.elciocestari.checkoutbff.infrastructure.config;

import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentMethodsPort;
import com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msmeiospagamento.MsMeiosPagamentoClientProperties;
import com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msmeiospagamento.MsMeiosPagamentoPaymentMethodsAdapter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(MsMeiosPagamentoClientProperties.class)
public class MsMeiosPagamentoClientConfiguration {
    @Bean
    PaymentMethodsPort paymentMethodsPort(MsMeiosPagamentoClientProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());

        RestClient restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
        return new MsMeiosPagamentoPaymentMethodsAdapter(restClient);
    }
}
