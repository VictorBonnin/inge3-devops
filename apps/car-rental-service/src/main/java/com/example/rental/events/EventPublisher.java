package com.example.rental.events;

/** Transport used by the relay. Publication must be confirmed before returning. */
public interface EventPublisher {

    void publish(OutboxEvent event);

    String transport();

    default boolean enabled() {
        return true;
    }
}
