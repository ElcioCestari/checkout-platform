package com.elciocestari.checkoutbff.application.usecase;

import com.elciocestari.checkoutbff.domain.exceptions.CartNotFoundException;
import com.elciocestari.checkoutbff.domain.exceptions.DuplicatePaymentException;
import com.elciocestari.checkoutbff.domain.exceptions.InvalidCheckoutException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentDeclinedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentMethodNotAvailableException;
import com.elciocestari.checkoutbff.domain.models.*;
import com.elciocestari.checkoutbff.domain.ports.inbound.CheckoutUseCase;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.EventPublisherPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentGatewayPort;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public class CheckoutService implements CheckoutUseCase {
    private final CartRepositoryPort cartRepository;
    private final PaymentGatewayPort paymentGateway;
    private final EventPublisherPort eventPublisher;

    public CheckoutService(
            CartRepositoryPort cartRepository,
            PaymentGatewayPort paymentGateway,
            EventPublisherPort eventPublisher
    ) {
        this.cartRepository = cartRepository;
        this.paymentGateway = paymentGateway;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public CheckoutResult execute(CheckoutCommand command) {
        if (command == null || command.cartId() == null
                || command.paymentMethodName() == null || command.paymentMethodName().isBlank()) {
            throw new InvalidCheckoutException("Cart ID and payment method are required");
        }

        UUID cartId = command.cartId();
        Cart cart = cartRepository.findById(cartId).orElseThrow(() -> new CartNotFoundException(cartId));
        if (cart.status() == CartStatus.APPROVED) {
            throw new DuplicatePaymentException(cartId);
        }
        PaymentMethod paymentMethod = cart.paymentMethods().stream()
                .filter(method -> method.matches(command.paymentMethodName()))
                .findFirst()
                .orElseThrow(() -> new PaymentMethodNotAvailableException(cartId));
        validatePaymentDetails(paymentMethod, command.lastDigits());
        if (!cartRepository.claimPayment(cartId)) {
            throw new DuplicatePaymentException(cartId);
        }

        boolean approved = false;
        try {
            BigDecimal amount = cart.products().stream()
                    .map(Product::price)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            var result = paymentGateway.processPayment(
                    paymentMethod,
                    amount,
                    command.lastDigits()
            );
            if (!result.approved()) {
                throw new PaymentDeclinedException(cartId);
            }

            cartRepository.approvePayment(cartId);
            approved = true;
            eventPublisher.publish(new PaymentApprovedEvent(
                    cartId,
                    amount,
                    Instant.now()
            ));

            return new CheckoutResult(cartId, "APROVADO", result.lastDigits(), result.pixKey());
        } finally {
            if (!approved) {
                cartRepository.releasePayment(cartId);
            }
        }
    }

    private void validatePaymentDetails(PaymentMethod method, String lastDigits) {
        if (!method.requiresCard() && lastDigits != null && !lastDigits.isBlank()) {
            throw new InvalidCheckoutException("Card digits must not be provided for Pix");
        }
        if (method.requiresCard() && (lastDigits == null || !lastDigits.matches("\\d{4}"))) {
            throw new InvalidCheckoutException("Exactly four card digits are required");
        }
    }
}
