package com.elciocestari.mspayment.gateway;

import com.elciocestari.mspayment.service.PaymentCommand;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Simulated payment gateway (no real integration). Cards ending in {@code 0002} are declined so the frontend
 * can demonstrate the error screen; every other card and every Pix payment is approved. Pix gets a simulated code.
 */
@Component
public class SimulatedPaymentGateway {
    static final String DECLINED_CARD_DIGITS = "0002";

    public GatewayResult charge(PaymentCommand command) {
        if (!command.methodType().requiresCard()) {
            return new GatewayResult(true, simulatedPixCode());
        }
        return new GatewayResult(!DECLINED_CARD_DIGITS.equals(command.cardLastDigits()), null);
    }

    private static String simulatedPixCode() {
        return "PIX-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    /**
     * @param pixCode simulated Pix code, only for approved Pix payments
     */
    public record GatewayResult(boolean approved, String pixCode) {
    }
}
