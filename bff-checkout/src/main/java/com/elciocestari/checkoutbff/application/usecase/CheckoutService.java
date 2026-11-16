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
import com.elciocestari.checkoutbff.domain.exceptions.PaymentServiceUnavailableException;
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
        // Computed before the cart is reserved: a failure here has no side effect.
        BigDecimal amount = cart.products().stream()
                .map(Product::price)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String currency = cart.products().getFirst().currency();

        // A cart left PROCESSING with a persisted key (unknown outcome, approval not recorded) is a repetition of that
        // same attempt: the same key is sent again and ms-payment answers with the original result instead of charging
        // twice. Otherwise this is a new attempt, with a new key persisted together with the claim.
        boolean repetition = cart.hasAttemptInProgress();
        UUID attemptKey;
        if (repetition) {
            attemptKey = cart.paymentAttemptKey();
        } else {
            attemptKey = UUID.randomUUID();
            if (!cartRepository.claimPayment(cartId, attemptKey)) {
                throw new DuplicatePaymentException(cartId);
            }
        }

        // The cart goes back to PENDING only when it is CERTAIN that nothing was charged. Safe by default: any other
        // outcome (approved, timeout, 5xx, 409, no result, failure to record APPROVED, unexpected error) keeps it
        // PROCESSING with its key, and the next checkout repeats the same attempt without charging twice.
        boolean nothingCharged = false;
        try {
            PaymentResult result;
            try {
                result = paymentProcessor.processPayment(
                        new PaymentOrder(cartId, paymentMethod, amount, currency, card, attemptKey)
                );
            } catch (PaymentServiceUnavailableException exception) {
                if (repetition) {
                    // this request was not processed, but an earlier one with the same key may have been charged
                    throw new PaymentNotConfirmedException(cartId, exception);
                }
                nothingCharged = true; // the only request of this attempt never reached ms-payment
                throw exception;
            }
            if (result == null) {
                throw new PaymentNotConfirmedException(
                        cartId, new IllegalStateException("Payment processor returned no result")
                );
            }
            if (!result.approved()) {
                nothingCharged = true; // ms-payment answered for this key: declined
                throw new PaymentDeclinedException(cartId);
            }

            // Charged: from here on nothing sets nothingCharged, so even if recording APPROVED fails (P1) the cart
            // is not released.
            cartRepository.approvePayment(cartId, attemptKey);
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
            if (nothingCharged) {
                cartRepository.releasePayment(cartId, attemptKey);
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
