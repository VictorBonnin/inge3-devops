package com.example.insurance.outbox;

import java.time.Clock;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.insurance.observability.CorrelationId;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Polling relay: claim one due row, publish it with confirmation, then mark
 * it PUBLISHED. A crash between the confirm and the mark republishes the row
 * later, so delivery is at-least-once and consumers must deduplicate eventId.
 */
@Component
public class OutboxRelay {

    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxStore store;
    private final EventPublisher publisher;
    private final Clock clock;
    private final boolean enabled;
    private final int batchSize;
    private final Counter published;
    private final Counter failures;

    public OutboxRelay(
            OutboxStore store,
            EventPublisher publisher,
            Clock clock,
            MeterRegistry meterRegistry,
            @Value("${events.outbox.enabled:true}") boolean enabled,
            @Value("${events.outbox.batch-size:50}") int batchSize) {
        this.store = store;
        this.publisher = publisher;
        this.clock = clock;
        this.enabled = enabled;
        this.batchSize = batchSize;
        this.published = Counter.builder("outbox.published")
                .description("Outbox rows confirmed by the transport")
                .tag("transport", publisher.transport())
                .register(meterRegistry);
        this.failures = Counter.builder("outbox.publication.failures")
                .description("Failed publication attempts")
                .tag("transport", publisher.transport())
                .register(meterRegistry);
    }

    @Scheduled(
            fixedDelayString = "${events.outbox.poll-delay-ms:500}",
            initialDelayString = "${events.outbox.initial-delay-ms:3000}")
    public void publishPending() {
        if (!enabled || !publisher.enabled()) {
            return;
        }
        for (int i = 0; i < batchSize; i++) {
            Optional<OutboxEvent> claimed;
            try {
                claimed = store.claimNext(clock.instant());
            } catch (RuntimeException databaseUnavailable) {
                LOGGER.warn("Outbox relay paused: MongoDB unavailable ({})", databaseUnavailable.getMessage());
                return;
            }
            if (claimed.isEmpty()) {
                return;
            }
            if (!publishOne(claimed.get())) {
                // The transport is probably down: stop the batch and retry on the next tick.
                return;
            }
        }
    }

    boolean publishOne(OutboxEvent event) {
        MDC.put(CorrelationId.MDC_KEY, event.getCorrelationId());
        MDC.put("eventId", event.getEventId());
        try {
            publisher.publish(event);
            store.markPublished(event, clock.instant());
            published.increment();
            LOGGER.info("Published {} v{} for {} via {} (attempt {})",
                    event.getEventType(), event.getEventVersion(), event.getAggregateId(),
                    publisher.transport(), event.getAttempts());
            return true;
        } catch (RuntimeException failure) {
            failures.increment();
            OutboxStatus next = store.markFailed(event, failure.getMessage(), clock.instant());
            LOGGER.warn("Publication of {} failed (attempt {}), row is now {}: {}",
                    event.getId(), event.getAttempts(), next, failure.getMessage());
            return false;
        } finally {
            MDC.remove(CorrelationId.MDC_KEY);
            MDC.remove("eventId");
        }
    }
}
