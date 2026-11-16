package com.elciocestari.mspayment.gateway;

import com.elciocestari.mspayment.service.PaymentCommand;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Simulated payment gateway (no real integration). Cards ending in {@code 0002} are declined so the frontend
 * can demonstrate the error screen; every other card and every Pix payment is approved. Pix gets a simulated code.
 * <p>
 * {@code payment.gateway.simulated-delay} (default 0) adds latency to each charge, to reproduce timeouts and
 * concurrent requests in local tests.
 */
@Component
public class SimulatedPaymentGateway {
    static final String DECLINED_CARD_DIGITS = "0002";

    private final Duration simulatedDelay;

    public SimulatedPaymentGateway() {
        this(Duration.ZERO);
    }

    @Autowired
    public SimulatedPaymentGateway(@Value("${payment.gateway.simulated-delay:0ms}") Duration simulatedDelay) {
        this.simulatedDelay = simulatedDelay;
    }

    public GatewayResult charge(PaymentCommand command) {
        simulateLatency();
        if (!command.methodType().requiresCard()) {
            return new GatewayResult(true, simulatedPixCode());
        }
        return new GatewayResult(!DECLINED_CARD_DIGITS.equals(command.cardLastDigits()), null);
    }

    private void simulateLatency() {
        if (simulatedDelay.isZero() || simulatedDelay.isNegative()) {
            return;
        }
        try {
            Thread.sleep(simulatedDelay);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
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
