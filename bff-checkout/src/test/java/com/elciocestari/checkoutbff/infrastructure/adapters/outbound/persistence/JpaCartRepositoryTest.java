package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

        assertTrue(repository.claimPayment(cartId));
        assertEquals(CartStatus.PROCESSING, status(cartId));

        repository.approvePayment(cartId);
        assertEquals(CartStatus.APPROVED, status(cartId));
        assertFalse(repository.claimPayment(cartId));
    }

    @Test
    void releaseReturnsCartToPendingSoItCanBeClaimedAgain() {
        UUID cartId = newPendingCart();
        repository.claimPayment(cartId);

        repository.releasePayment(cartId);

        assertEquals(CartStatus.PENDING, status(cartId));
        assertTrue(repository.claimPayment(cartId));
    }

    @Test
    void invalidTransitionsAreRejected() {
        UUID cartId = newPendingCart();

        assertThrows(IllegalStateException.class, () -> repository.approvePayment(cartId));
        assertThrows(IllegalStateException.class, () -> repository.releasePayment(cartId));
        assertEquals(CartStatus.PENDING, status(cartId));
    }

    @Test
    void unknownCartCannotBeClaimedOrApproved() {
        UUID unknown = UUID.randomUUID();

        assertFalse(repository.claimPayment(unknown));
        assertThrows(CartNotFoundException.class, () -> repository.approvePayment(unknown));
        assertThrows(CartNotFoundException.class, () -> repository.releasePayment(unknown));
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
                return repository.claimPayment(cartId);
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

    private CartStatus status(UUID cartId) {
        return repository.findById(cartId).orElseThrow().status();
    }
}
