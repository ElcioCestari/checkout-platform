package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.elciocestari.checkoutbff.domain.exceptions.CartNotFoundException;
import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentMethodType;
import com.elciocestari.checkoutbff.domain.models.Product;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Cart persistence against a real PostgreSQL (Testcontainers), including the concurrent claim that protects
 * against duplicate payments.
 */
@SpringBootTest
class JpaCartRepositoryTest {
    private static final Product PREMIUM = new Product(
            "premium", "Plano Premium", "Assinatura mensal com catálogo completo", new BigDecimal("39.90"), "BRL"
    );
    private static final Product BASICO = new Product(
            "basico", "Plano Básico", "Assinatura mensal com catálogo essencial", new BigDecimal("19.90"), "BRL"
    );
    private static final List<PaymentMethod> PAYMENT_METHODS = List.of(
            new PaymentMethod("Cartão de Crédito", PaymentMethodType.CREDIT_CARD),
            new PaymentMethod("Cartão de Débito", PaymentMethodType.DEBIT_CARD),
            new PaymentMethod("Pix", PaymentMethodType.PIX)
    );

    @Autowired
    private JpaCartRepository repository;

    @Test
    void savesAndLoadsCartKeepingOrderAndRepeatedProducts() {
        Cart cart = new Cart(UUID.randomUUID(), List.of(PREMIUM, BASICO, PREMIUM), PAYMENT_METHODS, CartStatus.PENDING);

        repository.save(cart);

        assertEquals(cart, repository.findById(cart.cartId()).orElseThrow());
    }

    @Test
    void unknownCartIsEmpty() {
        assertTrue(repository.findById(UUID.randomUUID()).isEmpty());
    }

    @Test
    void claimApproveAndRejectSecondClaim() {
        UUID cartId = newPendingCart();
        UUID key = UUID.randomUUID();

        assertTrue(repository.claimPayment(cartId, key));
        assertEquals(CartStatus.PROCESSING, status(cartId));

        repository.approvePayment(cartId, key);
        assertEquals(CartStatus.APPROVED, status(cartId));
        assertEquals(key, attemptKey(cartId));
        assertFalse(repository.claimPayment(cartId, UUID.randomUUID()));
        assertEquals(key, attemptKey(cartId), "a rejected claim does not overwrite the key");
    }

    @Test
    void claimPersistsTheAttemptKeySoItCanBeRecoveredLater() {
        UUID cartId = newPendingCart();
        UUID key = UUID.randomUUID();

        repository.claimPayment(cartId, key);

        // a fresh read from PostgreSQL, as after a BFF restart: the key is not kept in memory
        Cart reloaded = repository.findById(cartId).orElseThrow();
        assertEquals(CartStatus.PROCESSING, reloaded.status());
        assertEquals(key, reloaded.paymentAttemptKey());
        assertTrue(reloaded.hasAttemptInProgress());
    }

    @Test
    void releaseReturnsCartToPendingAndClearsTheKeySoTheNextAttemptGetsANewOne() {
        UUID cartId = newPendingCart();
        UUID first = UUID.randomUUID();
        repository.claimPayment(cartId, first);

        assertTrue(repository.releasePayment(cartId, first));

        assertEquals(CartStatus.PENDING, status(cartId));
        assertNull(attemptKey(cartId));
        UUID second = UUID.randomUUID();
        assertTrue(repository.claimPayment(cartId, second));
        assertEquals(second, attemptKey(cartId));
    }

    @Test
    void staleReleaseNeverReleasesAnotherAttempt() {
        UUID cartId = newPendingCart();
        UUID first = UUID.randomUUID();
        repository.claimPayment(cartId, first);
        repository.releasePayment(cartId, first);
        UUID second = UUID.randomUUID();
        repository.claimPayment(cartId, second);

        assertFalse(repository.releasePayment(cartId, first));

        assertEquals(CartStatus.PROCESSING, status(cartId));
        assertEquals(second, attemptKey(cartId));
    }

    @Test
    void approvingTheSameAttemptTwiceIsIdempotent() {
        UUID cartId = newPendingCart();
        UUID key = UUID.randomUUID();
        repository.claimPayment(cartId, key);
        repository.approvePayment(cartId, key);

        repository.approvePayment(cartId, key);

        assertEquals(CartStatus.APPROVED, status(cartId));
    }

    @Test
    void invalidTransitionsAreRejected() {
        UUID cartId = newPendingCart();

        assertThrows(IllegalStateException.class, () -> repository.approvePayment(cartId, UUID.randomUUID()));
        assertFalse(repository.releasePayment(cartId, UUID.randomUUID()));
        assertEquals(CartStatus.PENDING, status(cartId));

        UUID key = UUID.randomUUID();
        repository.claimPayment(cartId, key);
        assertThrows(IllegalStateException.class, () -> repository.approvePayment(cartId, UUID.randomUUID()));
        assertEquals(CartStatus.PROCESSING, status(cartId));
    }

    @Test
    void unknownCartCannotBeClaimedOrApproved() {
        UUID unknown = UUID.randomUUID();

        assertFalse(repository.claimPayment(unknown, UUID.randomUUID()));
        assertThrows(CartNotFoundException.class, () -> repository.approvePayment(unknown, UUID.randomUUID()));
        assertThrows(CartNotFoundException.class, () -> repository.releasePayment(unknown, UUID.randomUUID()));
    }

    @Test
    void onlyOneOfConcurrentClaimsSucceeds() throws Exception {
        UUID cartId = newPendingCart();
        int threads = 10;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            Callable<Boolean> claim = () -> {
                start.await();
                return repository.claimPayment(cartId, UUID.randomUUID());
            };
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(claim));
            }
            start.countDown();

            int granted = 0;
            for (Future<Boolean> result : results) {
                if (result.get()) {
                    granted++;
                }
            }
            assertEquals(1, granted);
        }
        assertEquals(CartStatus.PROCESSING, status(cartId));
    }

    private UUID newPendingCart() {
        Cart cart = new Cart(UUID.randomUUID(), List.of(PREMIUM), PAYMENT_METHODS, CartStatus.PENDING);
        repository.save(cart);
        return cart.cartId();
    }

    private UUID attemptKey(UUID cartId) {
        return repository.findById(cartId).orElseThrow().paymentAttemptKey();
    }

    private CartStatus status(UUID cartId) {
        return repository.findById(cartId).orElseThrow().status();
    }
}
