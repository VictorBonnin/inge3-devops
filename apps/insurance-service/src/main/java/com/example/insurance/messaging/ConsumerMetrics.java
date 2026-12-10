package com.example.insurance.messaging;

import java.time.Duration;
import java.util.Locale;

import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * events_consumed_total{consumer,type,version,outcome}: retirement evidence
 * for V1 (Lab 06) and duplicate rate. events_failures_total{disposition}:
 * retry growth and dead letters (Lab 07). events_lag: occurredAt -> handled.
 */
@Component
public class ConsumerMetrics {

    private final MeterRegistry registry;

    public ConsumerMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void consumed(String consumer, IncomingEvent event, HandlingOutcome outcome, String transport) {
        registry.counter("events.consumed",
                "consumer", consumer,
                "type", event.eventType(),
                "version", String.valueOf(event.eventVersion()),
                "outcome", outcome.name().toLowerCase(Locale.ROOT),
                "transport", transport).increment();
    }

    public void lag(String consumer, Duration lag) {
        Timer.builder("events.lag")
                .description("Time between occurredAt and successful handling")
                .tag("consumer", consumer)
                .register(registry)
                .record(lag.isNegative() ? Duration.ZERO : lag);
    }

    public void failure(String consumer, String disposition, String reason) {
        registry.counter("events.failures",
                "consumer", consumer,
                "disposition", disposition,
                "reason", reason).increment();
    }
}
