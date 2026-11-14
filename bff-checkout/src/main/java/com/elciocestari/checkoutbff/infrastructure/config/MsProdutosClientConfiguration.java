package com.elciocestari.checkoutbff.infrastructure.config;

import com.elciocestari.checkoutbff.domain.ports.outbound.ProductCatalogPort;
import com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msprodutos.MsProdutosClientProperties;
import com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msprodutos.MsProdutosProductCatalogAdapter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(MsProdutosClientProperties.class)
public class MsProdutosClientConfiguration {
    @Bean
    ProductCatalogPort productCatalogPort(MsProdutosClientProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());

        RestClient restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
        return new MsProdutosProductCatalogAdapter(restClient);
    }
}
