package com.example.insurance.outbox;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Publishes insurance facts to the insurance.events topic exchange. A row is marked PUBLISHED
 * only after a publisher confirm (the broker has taken responsibility for a
 * persistent message) and only if the message was routed to at least one
 * queue (mandatory flag + returns).
 */
@Component
@ConditionalOnProperty(name = "events.transport", havingValue = "rabbitmq")
public class RabbitEventPublisher implements EventPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final String exchange;
    private final long confirmTimeoutMs;
    private final String appId;

    public RabbitEventPublisher(
            RabbitTemplate rabbitTemplate,
            @Value("${events.rabbitmq.exchange:insurance.events}") String exchange,
            @Value("${events.rabbitmq.confirm-timeout-ms:5000}") long confirmTimeoutMs,
            @Value("${spring.application.name:insurance-service}") String appId) {
        this.rabbitTemplate = rabbitTemplate;
        this.exchange = exchange;
        this.confirmTimeoutMs = confirmTimeoutMs;
        this.appId = appId;
    }

    @Override
    public void publish(OutboxEvent event) {
        CorrelationData confirmation = new CorrelationData(event.getId());
        rabbitTemplate.send(exchange, event.getRoutingKey(), toMessage(event, appId), confirmation);
        CorrelationData.Confirm confirm;
        try {
            confirm = confirmation.getFuture().get(confirmTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new PublicationException("Interrupted while waiting for the publisher confirm", interrupted);
        } catch (ExecutionException | TimeoutException noConfirm) {
            throw new PublicationException("No publisher confirm for " + event.getId(), noConfirm);
        }
        if (!confirm.isAck()) {
            throw new PublicationException("Broker refused " + event.getId() + ": " + confirm.getReason());
        }
        ReturnedMessage returned = confirmation.getReturned();
        if (returned != null) {
            throw new PublicationException("Unroutable " + event.getRoutingKey() + ": " + returned.getReplyText());
        }
    }

    static Message toMessage(OutboxEvent event, String appId) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setContentEncoding(StandardCharsets.UTF_8.name());
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setMessageId(event.getEventId());
        properties.setType(event.getEventType());
        properties.setAppId(appId);
        properties.setCorrelationId(event.getCorrelationId());
        properties.setTimestamp(Date.from(event.getOccurredAt()));
        properties.setHeader("event-version", event.getEventVersion());
        properties.setHeader("aggregate-id", event.getAggregateId());
        return new Message(event.getPayload().getBytes(StandardCharsets.UTF_8), properties);
    }

    @Override
    public String transport() {
        return "rabbitmq";
    }
}
