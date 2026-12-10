package com.example.insurance.messaging;

import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import com.example.insurance.observability.CorrelationId;

/**
 * Transport-independent processing: parse the envelope, check that the
 * subscription accepts the contract, run the idempotent handler and record
 * metrics. Acknowledgement stays in the transport adapter.
 */
@Component
public class EventProcessor {

    private static final Logger LOGGER = LoggerFactory.getLogger(EventProcessor.class);

    private final EventParser parser;
    private final ConsumerMetrics metrics;
    private final Clock clock;

    public EventProcessor(EventParser parser, ConsumerMetrics metrics, Clock clock) {
        this.parser = parser;
        this.metrics = metrics;
        this.clock = clock;
    }

    public HandlingOutcome process(String raw, EventHandler handler, String transport) {
        IncomingEvent event = parser.parse(raw);
        String previousCorrelation = MDC.get(CorrelationId.MDC_KEY);
        String previousEvent = MDC.get("eventId");
        MDC.put(CorrelationId.MDC_KEY, event.correlationId() == null ? "" : event.correlationId());
        MDC.put("eventId", event.eventId());
        try {
            if (!handler.supports(event.eventType(), event.eventVersion())) {
                throw new PermanentEventException("UNSUPPORTED_CONTRACT",
                        event.eventType() + " v" + event.eventVersion() + " is not accepted by " + handler.consumer());
            }
            HandlingOutcome outcome = handler.handle(event);
            metrics.consumed(handler.consumer(), event, outcome, transport);
            metrics.lag(handler.consumer(), Duration.between(event.occurredAt(), clock.instant()));
            LOGGER.info("{} {} v{} -> {} via {}", handler.consumer(), event.eventType(), event.eventVersion(),
                    outcome, transport);
            return outcome;
        } finally {
            restore(CorrelationId.MDC_KEY, previousCorrelation);
            restore("eventId", previousEvent);
        }
    }

    /** Leaves the transport adapter's logging context intact for its ack/retry logs. */
    private static void restore(String key, String previous) {
        if (previous == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, previous);
        }
    }
}
