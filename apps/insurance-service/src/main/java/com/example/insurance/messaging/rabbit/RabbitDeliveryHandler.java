package com.example.insurance.messaging.rabbit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.example.insurance.messaging.ConsumerMetrics;
import com.example.insurance.messaging.EventHandler;
import com.example.insurance.messaging.EventProcessor;
import com.example.insurance.messaging.FailureClassifier;
import com.example.insurance.messaging.PermanentEventException;
import com.example.insurance.observability.CorrelationId;
import com.rabbitmq.client.Channel;

/**
 * Delivery policy (Lab 05), with manual acknowledgements:
 * <ul>
 * <li>success or duplicate: basicAck after the MongoDB commit;</li>
 * <li>permanent error: publish to events.dead-letter (confirmed), then ack;</li>
 * <li>transient error: basicReject(requeue=false) -> events.retry -> queue.retry
 * (TTL 5 s) -> back to the queue; x-death counts the attempts;</li>
 * <li>attempt >= max-attempts: dead letter, then ack;</li>
 * <li>dependency outage (MongoDB down): pause, then nack(requeue=true) without
 * consuming a business attempt.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "events.transport", havingValue = "rabbitmq")
public class RabbitDeliveryHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(RabbitDeliveryHandler.class);

    private final EventProcessor processor;
    private final RabbitTemplate rabbitTemplate;
    private final ConsumerMetrics metrics;
    private final Clock clock;
    private final String deadLetterExchange;
    private final int maxAttempts;
    private final long confirmTimeoutMs;
    private final long outagePauseMs;

    public RabbitDeliveryHandler(
            EventProcessor processor,
            RabbitTemplate rabbitTemplate,
            ConsumerMetrics metrics,
            Clock clock,
            @Value("${events.rabbitmq.dead-letter-exchange:events.dead-letter}") String deadLetterExchange,
            @Value("${events.consumer.max-attempts:4}") int maxAttempts,
            @Value("${events.rabbitmq.confirm-timeout-ms:5000}") long confirmTimeoutMs,
            @Value("${events.consumer.outage-pause-ms:2000}") long outagePauseMs) {
        this.processor = processor;
        this.rabbitTemplate = rabbitTemplate;
        this.metrics = metrics;
        this.clock = clock;
        this.deadLetterExchange = deadLetterExchange;
        this.maxAttempts = maxAttempts;
        this.confirmTimeoutMs = confirmTimeoutMs;
        this.outagePauseMs = outagePauseMs;
    }

    public void handle(Message message, Channel channel, String queue, EventHandler handler) throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        long attempt = previousRejections(message, queue) + 1;
        String raw = new String(message.getBody(), StandardCharsets.UTF_8);
        MDC.put(CorrelationId.MDC_KEY, Objects.toString(message.getMessageProperties().getCorrelationId(), ""));
        MDC.put("eventId", Objects.toString(message.getMessageProperties().getMessageId(), ""));
        try {
            dispatch(message, channel, queue, handler, tag, attempt, raw);
        } finally {
            MDC.remove(CorrelationId.MDC_KEY);
            MDC.remove("eventId");
        }
    }

    private void dispatch(
            Message message, Channel channel, String queue, EventHandler handler,
            long tag, long attempt, String raw) throws IOException {
        try {
            processor.process(raw, handler, "rabbitmq");
            channel.basicAck(tag, false);
        } catch (PermanentEventException permanent) {
            deadLetterThenAck(message, channel, queue, handler.consumer(), permanent.reason(),
                    permanent.getMessage(), attempt);
        } catch (RuntimeException failure) {
            if (FailureClassifier.isDependencyOutage(failure)) {
                metrics.failure(handler.consumer(), "requeued", "DEPENDENCY_UNAVAILABLE");
                LOGGER.warn("Dependency unavailable, delivery requeued without using an attempt: {}",
                        failure.getMessage());
                pause();
                channel.basicNack(tag, false, true);
            } else if (attempt >= maxAttempts) {
                deadLetterThenAck(message, channel, queue, handler.consumer(), "MAX_ATTEMPTS_EXCEEDED",
                        failure.toString(), attempt);
            } else {
                metrics.failure(handler.consumer(), "retry", failure.getClass().getSimpleName());
                LOGGER.warn("Attempt {}/{} failed, delivery sent to the retry queue: {}",
                        attempt, maxAttempts, failure.toString());
                channel.basicReject(tag, false);
            }
        }
    }

    private void deadLetterThenAck(
            Message message, Channel channel, String queue, String consumer,
            String reason, String error, long attempt) throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        try {
            publishDeadLetter(message, queue, consumer, reason, error, attempt);
            channel.basicAck(tag, false);
            metrics.failure(consumer, "dead_letter", reason);
            LOGGER.error("Message moved to {} ({}): {}", RabbitQueues.deadLetterQueue(queue), reason, error);
        } catch (RuntimeException deadLetterUnavailable) {
            // Never ack a message that is not safely stored elsewhere.
            LOGGER.error("Dead-letter publication failed, delivery goes to retry: {}",
                    deadLetterUnavailable.getMessage());
            channel.basicReject(tag, false);
        }
    }

    private void publishDeadLetter(
            Message original, String queue, String consumer, String reason, String error, long attempt) {
        MessageProperties source = original.getMessageProperties();
        MessageProperties properties = new MessageProperties();
        properties.setContentType(source.getContentType());
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setMessageId(source.getMessageId());
        properties.setType(source.getType());
        properties.setCorrelationId(source.getCorrelationId());
        properties.setAppId(source.getAppId());
        properties.setHeader("x-original-queue", queue);
        properties.setHeader("x-consumer", consumer);
        properties.setHeader("x-failure-reason", reason);
        properties.setHeader("x-failure-message", truncate(error));
        properties.setHeader("x-attempts", attempt);
        properties.setHeader("x-failed-at", clock.instant().toString());
        CorrelationData confirmation = new CorrelationData(Objects.toString(source.getMessageId(), "unknown"));
        rabbitTemplate.send(deadLetterExchange, queue, new Message(original.getBody(), properties), confirmation);
        try {
            CorrelationData.Confirm confirm = confirmation.getFuture().get(confirmTimeoutMs, TimeUnit.MILLISECONDS);
            if (!confirm.isAck() || confirmation.getReturned() != null) {
                throw new IllegalStateException("Dead letter not accepted by the broker");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while dead-lettering", interrupted);
        } catch (ExecutionException | TimeoutException noConfirm) {
            throw new IllegalStateException("No confirm for the dead letter", noConfirm);
        }
    }

    /** Number of earlier client rejections from this queue, as recorded by the broker. */
    static long previousRejections(Message message, String queue) {
        List<Map<String, ?>> deaths = message.getMessageProperties().getXDeathHeader();
        if (deaths == null) {
            return 0;
        }
        return deaths.stream()
                .filter(death -> queue.equals(String.valueOf(death.get("queue"))))
                .filter(death -> "rejected".equals(String.valueOf(death.get("reason"))))
                .mapToLong(death -> death.get("count") instanceof Number count ? count.longValue() : 0)
                .sum();
    }

    private void pause() {
        try {
            Thread.sleep(outagePauseMs);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static String truncate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
