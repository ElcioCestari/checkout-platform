package com.elciocestari.checkoutbff.infrastructure.config;

import com.elciocestari.checkoutbff.application.usecase.CheckoutService;
import com.elciocestari.checkoutbff.application.usecase.PreCheckoutService;
import com.elciocestari.checkoutbff.application.ports.inbound.CheckoutUseCase;
import com.elciocestari.checkoutbff.application.ports.inbound.PreCheckoutUseCase;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.EventPublisherPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentProcessorPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentMethodsPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.ProductCatalogPort;
import java.time.Clock;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableAsync
public class UseCaseConfiguration {
    @Bean
    PreCheckoutUseCase preCheckoutUseCase(
            ProductCatalogPort productCatalog,
            PaymentMethodsPort paymentMethodsPort,
            CartRepositoryPort cartRepository
    ) {
        return new PreCheckoutService(productCatalog, paymentMethodsPort, cartRepository);
    }

    @Bean
    CheckoutUseCase checkoutUseCase(
            CartRepositoryPort cartRepository,
            PaymentProcessorPort paymentProcessor,
            EventPublisherPort eventPublisher,
            Clock clock
    ) {
        return new CheckoutService(cartRepository, paymentProcessor, eventPublisher, clock);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ThreadPoolTaskExecutor checkoutEventExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("checkout-event-");
        executor.setTaskDecorator(mdcTaskDecorator());
        return executor;
    }

    private TaskDecorator mdcTaskDecorator() {
        return task -> {
            var contextMap = MDC.getCopyOfContextMap();
            return () -> {
                if (contextMap != null) {
                    MDC.setContextMap(contextMap);
                }
                try {
                    task.run();
                } finally {
                    MDC.clear();
                }
            };
        };
    }
}
