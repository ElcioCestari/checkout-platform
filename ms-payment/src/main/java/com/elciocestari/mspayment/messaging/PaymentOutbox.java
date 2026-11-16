package com.elciocestari.mspayment.messaging;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@code payment_outbox} table. Every method joins the caller's transaction and requires one: adding an event
 * only makes sense together with the result it announces, and locking pending rows only lasts while the
 * publisher's transaction is open.
 */
@Component
public class PaymentOutbox {
    /** A pending event, with its JSON exactly as stored. */
    public record PendingEvent(UUID eventId, String routingKey, String payload) {
    }

    private final PaymentOutboxJpaRepository jpaRepository;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    PaymentOutbox(PaymentOutboxJpaRepository jpaRepository, JsonMapper jsonMapper, Clock clock) {
        this.jpaRepository = jpaRepository;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void add(PaymentResultEvent event) {
        jpaRepository.save(new PaymentOutboxJpaEntity(event, jsonMapper.writeValueAsString(event), clock.instant()));
    }

    /**
     * Locks up to {@code limit} pending events, oldest first, skipping those locked by another instance
     * ({@code FOR UPDATE SKIP LOCKED}).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<PendingEvent> lockPending(int limit) {
        return jpaRepository.findByPublishedAtIsNullOrderByCreatedAtAsc(Limit.of(limit)).stream()
                .map(PaymentOutboxJpaEntity::toPendingEvent)
                .toList();
    }

    /**
     * Marks a locked event as published. The entity loaded by {@link #lockPending} is still managed in this
     * transaction: no SELECT, and the UPDATE is written when the transaction commits.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void markPublished(UUID eventId, Instant publishedAt) {
        jpaRepository.getReferenceById(eventId).markPublished(publishedAt);
    }
}
