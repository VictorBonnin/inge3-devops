package com.example.insurance.messaging;

/** One logical consumer (subscription) and the contracts it accepts. */
public interface EventHandler {

    String consumer();

    boolean supports(String eventType, int eventVersion);

    HandlingOutcome handle(IncomingEvent event);
}
