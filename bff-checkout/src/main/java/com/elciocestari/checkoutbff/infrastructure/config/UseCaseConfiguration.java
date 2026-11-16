package com.elciocestari.checkoutbff.infrastructure.config;

import com.elciocestari.checkoutbff.application.usecase.CheckoutService;
import com.elciocestari.checkoutbff.application.usecase.PaymentReconciliationService;
import com.elciocestari.checkoutbff.application.usecase.PreCheckoutService;
import com.elciocestari.checkoutbff.application.ports.inbound.CheckoutUseCase;
import com.elciocestari.checkoutbff.application.ports.inbound.PreCheckoutUseCase;
import com.elciocestari.checkoutbff.application.ports.inbound.ReconcilePaymentUseCase;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentProcessorPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentMethodsPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.ProductCatalogPort;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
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
            Clock clock
    ) {
        return new CheckoutService(cartRepository, paymentProcessor, clock);
    }

    @Bean
    ReconcilePaymentUseCase reconcilePaymentUseCase(CartRepositoryPort cartRepository) {
        return new PaymentReconciliationService(cartRepository);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
