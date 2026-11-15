package com.elciocestari.checkoutbff.infrastructure.config;

import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentProcessorPort;
import com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.mspayment.MsPaymentClientProperties;
import com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.mspayment.MsPaymentPaymentProcessorAdapter;
import java.net.http.HttpClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(MsPaymentClientProperties.class)
public class MsPaymentClientConfiguration {
    @Bean
    PaymentProcessorPort paymentProcessorPort(MsPaymentClientProperties properties) {
        // JDK HttpClient (instead of HttpURLConnection): it reports a connect timeout with its own exception type
        // (HttpConnectTimeoutException), so the adapter can tell "request never sent" from "no answer received".
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());

        RestClient restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
        return new MsPaymentPaymentProcessorAdapter(restClient);
    }
}
