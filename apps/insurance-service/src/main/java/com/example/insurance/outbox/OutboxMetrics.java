package com.example.insurance.outbox;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Gauges refreshed in the background so that a Prometheus scrape never waits
 * for MongoDB: outbox_events{status} and outbox_oldest_unpublished_age_seconds
 * feed the "outbox age" alert of Lab 07.
 */
@Component
public class OutboxMetrics {

    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxMetrics.class);

    private final OutboxStore store;
    private final Clock clock;
    private final Map<OutboxStatus, AtomicLong> counts = new ConcurrentHashMap<>();
    private final AtomicLong oldestAgeSeconds = new AtomicLong();

    public OutboxMetrics(OutboxStore store, Clock clock, MeterRegistry meterRegistry) {
        this.store = store;
        this.clock = clock;
        for (OutboxStatus status : OutboxStatus.values()) {
            AtomicLong value = new AtomicLong();
            counts.put(status, value);
            Gauge.builder("outbox.events", value, AtomicLong::get)
                    .description("Outbox rows by relay state")
                    .tag("status", status.name())
                    .register(meterRegistry);
        }
        Gauge.builder("outbox.oldest.unpublished.age", oldestAgeSeconds, AtomicLong::get)
                .description("Age of the oldest PENDING or PUBLISHING row")
                .baseUnit("seconds")
                .register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "${events.outbox.metrics-delay-ms:10000}", initialDelay = 5000)
    public void refresh() {
        try {
            store.countByStatus().forEach((status, count) -> counts.get(status).set(count));
            oldestAgeSeconds.set(store.oldestUnpublished()
                    .map(event -> Duration.between(event.getOccurredAt(), clock.instant()).toSeconds())
                    .orElse(0L));
        } catch (RuntimeException unavailable) {
            LOGGER.debug("Outbox metrics not refreshed: {}", unavailable.getMessage());
        }
    }

    public Map<String, Object> snapshot() {
        refresh();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        counts.forEach((status, value) -> snapshot.put(status.name(), value.get()));
        snapshot.put("oldestUnpublishedAgeSeconds", oldestAgeSeconds.get());
        return snapshot;
    }
}
