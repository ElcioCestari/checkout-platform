package com.elciocestari.checkoutbff.application.usecase;

import com.elciocestari.checkoutbff.application.command.PaymentResultCommand;
import com.elciocestari.checkoutbff.application.ports.inbound.ReconcilePaymentUseCase;
import com.elciocestari.checkoutbff.application.result.ReconciliationOutcome;
import com.elciocestari.checkoutbff.domain.exceptions.CartNotFoundException;
import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.ports.outbound.CartRepositoryPort;
import java.util.Objects;
import java.util.UUID;

/**
 * Same transitions as the checkout, guarded by the attempt key: a result only changes a cart that still holds that
 * attempt. Running at the same time as a checkout of the same cart is safe, because both use the same conditional
 * updates ({@code approvePayment} is idempotent for the same key, {@code releasePayment} is a no-op for a stale one).
 */
public class PaymentReconciliationService implements ReconcilePaymentUseCase {
    private final CartRepositoryPort cartRepository;

    public PaymentReconciliationService(CartRepositoryPort cartRepository) {
        this.cartRepository = cartRepository;
    }

    @Override
    public ReconciliationOutcome execute(PaymentResultCommand command) {
        Objects.requireNonNull(command.cartId(), "cartId");
        Objects.requireNonNull(command.attemptKey(), "attemptKey");
        UUID cartId = command.cartId();
        UUID key = command.attemptKey();

        Cart cart = cartRepository.findById(cartId).orElseThrow(() -> new CartNotFoundException(cartId));

        if (!command.approved()) {
            return cartRepository.releasePayment(cartId, key) ? ReconciliationOutcome.RELEASED
                    : ReconciliationOutcome.STALE;
        }
        if (!key.equals(cart.paymentAttemptKey())) {
            return ReconciliationOutcome.CHARGED_WITHOUT_ATTEMPT;
        }
        if (cart.status() == CartStatus.APPROVED) {
            return ReconciliationOutcome.ALREADY_APPROVED;
        }
        // PROCESSING with this key (a cart holding a key is never PENDING). If a checkout approves it meanwhile,
        // approvePayment sees the same key already approved and does nothing.
        cartRepository.approvePayment(cartId, key);
        return ReconciliationOutcome.APPROVED;
    }
}
