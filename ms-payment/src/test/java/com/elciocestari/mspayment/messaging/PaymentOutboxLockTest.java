package com.elciocestari.mspayment.messaging;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.elciocestari.mspayment.entity.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Two publishers at the same time (real PostgreSQL): the second one neither waits for nor gets the events locked by
 * the first ({@code FOR UPDATE SKIP LOCKED}), so instances never send the same row concurrently.
 */
@SpringBootTest
class PaymentOutboxLockTest {
    @Autowired
    private PaymentOutbox outbox;
    @Autowired
    private JdbcClient jdbcClient;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void eventsLockedByOnePublisherAreSkippedByAnother() throws Exception {
        UUID eventId = pendingEvent();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        CompletableFuture<List<UUID>> first = CompletableFuture.supplyAsync(() -> transaction.execute(status -> {
            List<UUID> ids = ids(outbox.lockPending(10_000));
            locked.countDown();
            await(release);
            return ids;
        }));
        assertTrue(locked.await(10, TimeUnit.SECONDS));

        long start = System.nanoTime();
        List<UUID> second = transaction.execute(status -> ids(outbox.lockPending(10_000)));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        release.countDown();

        assertTrue(first.get(10, TimeUnit.SECONDS).contains(eventId), "the first publisher locked the event");
        assertFalse(second.contains(eventId), "the second publisher must skip the locked event");
        assertTrue(elapsedMillis < 2_000, "the second publisher must not wait for the lock: " + elapsedMillis + "ms");
    }

    private UUID pendingEvent() {
        UUID paymentId = UUID.randomUUID();
        jdbcClient.sql("""
                        insert into payment (payment_id, idempotency_key, cart_id, method_name, method_type, amount,
                                             currency, status, processed_at)
                        values (:paymentId, :key, :cartId, 'Pix', 'PIX', 10.00, 'BRL', 'APPROVED', now())
                        """)
                .param("paymentId", paymentId)
                .param("key", UUID.randomUUID())
                .param("cartId", UUID.randomUUID())
                .update();
        PaymentResultEvent event = new PaymentResultEvent(UUID.randomUUID(), "PaymentApproved", paymentId,
                UUID.randomUUID(), UUID.randomUUID(), PaymentStatus.APPROVED,
                new BigDecimal("10.00"), "BRL", Instant.now());
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> outbox.add(event));
        return event.eventId();
    }

    private static List<UUID> ids(List<PaymentOutbox.PendingEvent> events) {
        return events.stream().map(PaymentOutbox.PendingEvent::eventId).toList();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
