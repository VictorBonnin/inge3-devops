package com.example.insurance.outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** events.transport=none: rows stay PENDING in the outbox until a transport exists. */
@Component
@ConditionalOnProperty(name = "events.transport", havingValue = "none", matchIfMissing = true)
public class DisabledEventPublisher implements EventPublisher {

    @Override
    public void publish(OutboxEvent event) {
        throw new PublicationException("No event transport configured");
    }

    @Override
    public String transport() {
        return "none";
    }

    @Override
    public boolean enabled() {
        return false;
    }
}
