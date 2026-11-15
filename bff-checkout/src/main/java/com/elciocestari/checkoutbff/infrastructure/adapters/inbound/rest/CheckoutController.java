package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest;

import com.elciocestari.checkoutbff.domain.exceptions.InvalidCheckoutException;
import com.elciocestari.checkoutbff.application.command.CardInput;
import com.elciocestari.checkoutbff.application.command.CheckoutCommand;
import com.elciocestari.checkoutbff.application.command.PreCheckoutCommand;
import com.elciocestari.checkoutbff.application.ports.inbound.CheckoutUseCase;
import com.elciocestari.checkoutbff.application.ports.inbound.PreCheckoutUseCase;
import com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto.CheckoutRequest;
import com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto.CheckoutResponse;
import com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto.PreCheckoutRequest;
import com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto.PreCheckoutResponse;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import java.util.UUID;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/operations")
public class CheckoutController {
    private final PreCheckoutUseCase preCheckoutUseCase;
    private final CheckoutUseCase checkoutUseCase;

    public CheckoutController(PreCheckoutUseCase preCheckoutUseCase, CheckoutUseCase checkoutUseCase) {
        this.preCheckoutUseCase = preCheckoutUseCase;
        this.checkoutUseCase = checkoutUseCase;
    }

    @PostMapping("/pre-checkout")
    public PreCheckoutResponse preCheckout(@RequestBody PreCheckoutRequest request) {
        if (request == null || request.products() == null) {
            throw new InvalidCheckoutException("Products are required");
        }
        return PreCheckoutResponse.from(preCheckoutUseCase.execute(new PreCheckoutCommand(
                request.products().stream()
                        .map(product -> product == null ? null : product.slug())
                        .toList()
        )));
    }

    /**
     * Limited by the {@code checkout} rate limiter (configured in {@code application.yaml}). Requests over the
     * limit are rejected with {@code RequestNotPermitted} before the use case runs.
     */
    @PostMapping("/checkout")
    @RateLimiter(name = "checkout")
    public CheckoutResponse checkout(@RequestBody CheckoutRequest request) {
        if (request == null || request.cartId() == null || request.paymentMethod() == null
                || request.paymentMethod().name() == null) {
            throw new InvalidCheckoutException("Cart ID and payment method are required");
        }

        UUID cartId;
        try {
            cartId = UUID.fromString(request.cartId());
        } catch (IllegalArgumentException exception) {
            throw new InvalidCheckoutException("Cart ID is invalid");
        }

        return CheckoutResponse.from(checkoutUseCase.execute(
                new CheckoutCommand(cartId, request.paymentMethod().name(), toCardInput(request.paymentMethod().card()))
        ));
    }

    private static CardInput toCardInput(CheckoutRequest.CardRequest card) {
        return card == null ? null : new CardInput(card.holderName(), card.number(), card.expiry(), card.cvv());
    }
}
