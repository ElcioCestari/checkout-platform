package com.elciocestari.checkoutbff.application.usecase;

import com.elciocestari.checkoutbff.application.command.CardInput;
import com.elciocestari.checkoutbff.application.command.CheckoutCommand;
import com.elciocestari.checkoutbff.application.ports.inbound.CheckoutUseCase;
import com.elciocestari.checkoutbff.application.result.CheckoutResult;
import com.elciocestari.checkoutbff.domain.exceptions.CartNotFoundException;
import com.elciocestari.checkoutbff.domain.exceptions.DuplicatePaymentException;
import com.elciocestari.checkoutbff.domain.exceptions.InvalidCardException;
import com.elciocestari.checkoutbff.domain.exceptions.InvalidCheckoutException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentDeclinedException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentMethodNotAvailableException;
import com.elciocestari.checkoutbff.domain.exceptions.PaymentNotConfirmedException;
import com.elciocestari.checkoutbff.domain.models.*;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.EventPublisherPort;
import com.elciocestari.checkoutbff.domain.ports.outbound.PaymentProcessorPort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CheckoutService implements CheckoutUseCase {
    private static final Pattern CARD_NUMBER = Pattern.compile("\\d{13,19}");
    private static final Pattern CVV = Pattern.compile("\\d{3,4}");
    private static final Pattern EXPIRY = Pattern.compile("(0[1-9]|1[0-2])/(\\d{2}|\\d{4})");

    private final CartRepositoryPort cartRepository;
    private final PaymentProcessorPort paymentProcessor;
    private final EventPublisherPort eventPublisher;
    private final Clock clock;

    public CheckoutService(
            CartRepositoryPort cartRepository,
            PaymentProcessorPort paymentProcessor,
            EventPublisherPort eventPublisher,
            Clock clock
    ) {
        this.cartRepository = cartRepository;
        this.paymentProcessor = paymentProcessor;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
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
        PaymentCard card = sanitizeCard(cartId, paymentMethod, command.card());
        if (!cartRepository.claimPayment(cartId)) {
            throw new DuplicatePaymentException(cartId);
        }

        boolean approved = false;
        // Set when the payment service may have charged without confirming it: the cart must then stay PROCESSING.
        boolean outcomeUnknown = false;
        try {
            BigDecimal amount = cart.products().stream()
                    .map(Product::price)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            String currency = cart.products().getFirst().currency();
            PaymentResult result;
            try {
                result = paymentProcessor.processPayment(new PaymentOrder(cartId, paymentMethod, amount, currency, card));
            } catch (PaymentNotConfirmedException exception) {
                outcomeUnknown = true;
                throw exception;
            }
            if (!result.approved()) {
                throw new PaymentDeclinedException(cartId);
            }

            cartRepository.approvePayment(cartId);
            approved = true;
            Instant paidAt = result.processedAt();
            eventPublisher.publish(new PaymentApprovedEvent(cartId, amount, paidAt));

            return new CheckoutResult(
                    cartId,
                    "APROVADO",
                    paidAt,
                    new CheckoutResult.Payment(paymentMethod.name(), result.lastDigits(), amount, currency),
                    cart.products()
            );
        } finally {
            if (!approved && !outcomeUnknown) {
                cartRepository.releasePayment(cartId);
            }
        }
    }

    private PaymentCard sanitizeCard(UUID cartId, PaymentMethod method, CardInput card) {
        if (!method.requiresCard()) {
            if (card != null) {
                throw new InvalidCardException(cartId, "Card data must not be provided for " + method.name());
            }
            return null;
        }
        if (card == null) {
            throw new InvalidCardException(cartId, "Card data is required for " + method.name());
        }
        if (card.holderName() == null || card.holderName().isBlank()) {
            throw new InvalidCardException(cartId, "Card holder name is required");
        }
        String number = card.number() == null ? "" : card.number().replaceAll("[\\s-]", "");
        if (!CARD_NUMBER.matcher(number).matches()) {
            throw new InvalidCardException(cartId, "Card number is invalid");
        }
        if (card.cvv() == null || !CVV.matcher(card.cvv()).matches()) {
            throw new InvalidCardException(cartId, "Card CVV is invalid");
        }
        YearMonth expiry = parseExpiry(cartId, card.expiry());
        if (expiry.isBefore(YearMonth.now(clock))) {
            throw new InvalidCardException(cartId, "Card is expired");
        }
        return new PaymentCard(card.holderName().trim(), number.substring(number.length() - 4), expiry);
    }

    private YearMonth parseExpiry(UUID cartId, String expiry) {
        Matcher matcher = expiry == null ? null : EXPIRY.matcher(expiry.trim());
        if (matcher == null || !matcher.matches()) {
            throw new InvalidCardException(cartId, "Card expiry must be MM/YY or MM/YYYY");
        }
        int month = Integer.parseInt(matcher.group(1));
        String yearText = matcher.group(2);
        int year = yearText.length() == 2 ? 2000 + Integer.parseInt(yearText) : Integer.parseInt(yearText);
        return YearMonth.of(year, month);
    }
}
