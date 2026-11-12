package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.events;

import com.elciocestari.checkoutbff.domain.models.PaymentApprovedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class PaymentApprovedEventLogger {
    private static final Logger log = LoggerFactory.getLogger(PaymentApprovedEventLogger.class);

    @EventListener
    public void onPaymentApproved(PaymentApprovedEvent event) {
        log.atInfo()
                .addKeyValue("cartId", event.cartId())
                .addKeyValue("amount", event.amount())
                .addKeyValue("approvedAt", event.approvedAt())
                .log("Payment approved event published");
    }
}
