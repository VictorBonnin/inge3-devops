package com.example.insurance.messaging.rabbit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Queue names declared by infra/rabbitmq/definitions.json (platform-owned topology). */
@Component
@ConditionalOnProperty(name = "events.transport", havingValue = "rabbitmq")
public class RabbitQueues {

    private final String insurance;
    private final String rentalQuery;

    public RabbitQueues(
            @Value("${events.rabbitmq.queues.insurance}") String insurance,
            @Value("${events.rabbitmq.queues.rental-query}") String rentalQuery) {
        this.insurance = insurance;
        this.rentalQuery = rentalQuery;
    }

    public String queueOf(String consumer) {
        return switch (consumer) {
            case "insurance" -> insurance;
            case "rental-query" -> rentalQuery;
            default -> throw new IllegalArgumentException("Unknown consumer " + consumer);
        };
    }

    public static String deadLetterQueue(String queue) {
        return queue + ".dlq";
    }
}
