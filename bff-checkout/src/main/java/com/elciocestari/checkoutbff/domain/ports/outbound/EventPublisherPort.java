package com.elciocestari.checkoutbff.domain.ports.outbound;

import com.elciocestari.checkoutbff.domain.models.PaymentApprovedEvent;

public interface EventPublisherPort {
    void publish(PaymentApprovedEvent event);
}
