package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.events;

import com.elciocestari.checkoutbff.domain.models.PaymentApprovedEvent;
import com.elciocestari.checkoutbff.domain.ports.outbound.EventPublisherPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Component
public class AsyncEventPublisherAdapter implements EventPublisherPort {
    private final ApplicationEventPublisher applicationEventPublisher;

    public AsyncEventPublisherAdapter(ApplicationEventPublisher applicationEventPublisher) {
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Override
    @Async("checkoutEventExecutor")
    public void publish(PaymentApprovedEvent event) {
        applicationEventPublisher.publishEvent(event);
    }
}
