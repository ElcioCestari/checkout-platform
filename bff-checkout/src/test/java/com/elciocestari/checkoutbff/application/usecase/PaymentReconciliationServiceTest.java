package com.elciocestari.checkoutbff.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.elciocestari.checkoutbff.application.command.PaymentResultCommand;
import com.elciocestari.checkoutbff.application.result.ReconciliationOutcome;
import com.elciocestari.checkoutbff.domain.exceptions.CartNotFoundException;
import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentMethodType;
import com.elciocestari.checkoutbff.domain.models.Product;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PaymentReconciliationServiceTest {
    private final UUID cartId = UUID.randomUUID();
    private final UUID key = UUID.randomUUID();
    private InMemoryCartRepository cartRepository;
    private PaymentReconciliationService service;

    @BeforeEach
    void setUp() {
        cartRepository = new InMemoryCartRepository();
        service = new PaymentReconciliationService(cartRepository);
    }

    @Test
    void approvedResultCompletesTheCartWaitingForThatAttempt() {
        cart(CartStatus.PROCESSING, key);

        assertEquals(ReconciliationOutcome.APPROVED, service.execute(approved(key)));
        assertEquals(CartStatus.APPROVED, cartRepository.status(cartId));
    }

    @Test
    void repeatedApprovedResultChangesNothing() {
        cart(CartStatus.PROCESSING, key);
        service.execute(approved(key));

        assertEquals(ReconciliationOutcome.ALREADY_APPROVED, service.execute(approved(key)));
        assertEquals(CartStatus.APPROVED, cartRepository.status(cartId));
    }

    @Test
    void approvedResultForACartApprovedByTheCheckoutChangesNothing() {
        cart(CartStatus.APPROVED, key);

        assertEquals(ReconciliationOutcome.ALREADY_APPROVED, service.execute(approved(key)));
    }

    @Test
    void approvedResultOfAnotherAttemptIsReportedAndChangesNothing() {
        UUID current = UUID.randomUUID();
        cart(CartStatus.PROCESSING, current);

        assertEquals(ReconciliationOutcome.CHARGED_WITHOUT_ATTEMPT, service.execute(approved(key)));
        assertEquals(CartStatus.PROCESSING, cartRepository.status(cartId));
        assertEquals(current, cartRepository.findById(cartId).orElseThrow().paymentAttemptKey());
    }

    @Test
    void approvedResultForAPendingCartIsReportedAndChangesNothing() {
        cart(CartStatus.PENDING, null);

        assertEquals(ReconciliationOutcome.CHARGED_WITHOUT_ATTEMPT, service.execute(approved(key)));
        assertEquals(CartStatus.PENDING, cartRepository.status(cartId));
    }

    @Test
    void declinedResultReleasesTheCartWaitingForThatAttempt() {
        cart(CartStatus.PROCESSING, key);

        assertEquals(ReconciliationOutcome.RELEASED, service.execute(declined(key)));
        assertEquals(CartStatus.PENDING, cartRepository.status(cartId));
        assertNull(cartRepository.findById(cartId).orElseThrow().paymentAttemptKey());
    }

    @Test
    void declinedResultOfAnOldAttemptDoesNotReleaseTheCurrentOne() {
        UUID current = UUID.randomUUID();
        cart(CartStatus.PROCESSING, current);

        assertEquals(ReconciliationOutcome.STALE, service.execute(declined(key)));
        assertEquals(CartStatus.PROCESSING, cartRepository.status(cartId));
        assertEquals(current, cartRepository.findById(cartId).orElseThrow().paymentAttemptKey());
    }

    @Test
    void repeatedDeclinedResultChangesNothing() {
        cart(CartStatus.PROCESSING, key);
        service.execute(declined(key));

        assertEquals(ReconciliationOutcome.STALE, service.execute(declined(key)));
        assertEquals(CartStatus.PENDING, cartRepository.status(cartId));
    }

    @Test
    void unknownCartIsAnError() {
        assertThrows(CartNotFoundException.class, () -> service.execute(approved(key)));
        assertThrows(CartNotFoundException.class, () -> service.execute(declined(key)));
    }

    private void cart(CartStatus status, UUID attemptKey) {
        cartRepository.save(new Cart(cartId,
                List.of(new Product("premium", "Plano Premium", "Plano", new BigDecimal("39.90"), "BRL")),
                List.of(new PaymentMethod("Pix", PaymentMethodType.PIX)),
                status, attemptKey));
    }

    private PaymentResultCommand approved(UUID attemptKey) {
        return new PaymentResultCommand(cartId, attemptKey, true);
    }

    private PaymentResultCommand declined(UUID attemptKey) {
        return new PaymentResultCommand(cartId, attemptKey, false);
    }
}
