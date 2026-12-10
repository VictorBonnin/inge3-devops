package com.example.insurance.messaging.rabbit;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.example.insurance.messaging.DeadLetterAdmin;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.GetResponse;

/**
 * Peek: basicGet without ack, then nack(requeue) so the DLQ is unchanged.
 * Replay: basicGet, republish the original body to the consumer queue through
 * the default exchange (no x-death header, so attempts restart), wait for the
 * confirm, and only then ack the dead letter: a crash replays twice, never zero
 * times, and the idempotent handlers absorb the duplicate.
 */
@Component
@ConditionalOnProperty(name = "events.transport", havingValue = "rabbitmq")
public class RabbitDeadLetterAdmin implements DeadLetterAdmin {

    private final RabbitTemplate rabbitTemplate;
    private final RabbitQueues queues;
    private final Clock clock;

    public RabbitDeadLetterAdmin(RabbitTemplate rabbitTemplate, RabbitQueues queues, Clock clock) {
        this.rabbitTemplate = rabbitTemplate;
        this.queues = queues;
        this.clock = clock;
    }

    @Override
    public List<Map<String, Object>> peek(String consumer, int limit) {
        String deadLetterQueue = RabbitQueues.deadLetterQueue(queues.queueOf(consumer));
        return rabbitTemplate.execute(channel -> {
            List<Map<String, Object>> items = new ArrayList<>();
            long lastTag = -1;
            for (int i = 0; i < limit; i++) {
                GetResponse response = channel.basicGet(deadLetterQueue, false);
                if (response == null) {
                    break;
                }
                lastTag = response.getEnvelope().getDeliveryTag();
                items.add(describe(response));
            }
            if (lastTag >= 0) {
                channel.basicNack(lastTag, true, true);
            }
            return items;
        });
    }

    @Override
    public int replay(String consumer, int limit) {
        String queue = queues.queueOf(consumer);
        String deadLetterQueue = RabbitQueues.deadLetterQueue(queue);
        Integer replayed = rabbitTemplate.execute(channel -> {
            int count = 0;
            for (int i = 0; i < limit; i++) {
                GetResponse response = channel.basicGet(deadLetterQueue, false);
                if (response == null) {
                    break;
                }
                AMQP.BasicProperties source = response.getProps();
                MessageProperties properties = new MessageProperties();
                properties.setContentType(source.getContentType());
                properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                properties.setMessageId(source.getMessageId());
                properties.setType(source.getType());
                properties.setCorrelationId(source.getCorrelationId());
                properties.setAppId(source.getAppId());
                properties.setHeader("x-replayed-at", clock.instant().toString());
                properties.setHeader("x-replayed-from", deadLetterQueue);
                Object reason = source.getHeaders() == null ? null : source.getHeaders().get("x-failure-reason");
                properties.setHeader("x-previous-failure", Objects.toString(reason, "unknown"));
                CorrelationData confirmation = new CorrelationData(Objects.toString(source.getMessageId(), "replay"));
                try {
                    rabbitTemplate.send("", queue, new Message(response.getBody(), properties), confirmation);
                    CorrelationData.Confirm confirm = confirmation.getFuture().get(5, TimeUnit.SECONDS);
                    if (!confirm.isAck() || confirmation.getReturned() != null) {
                        throw new IllegalStateException("Replay not confirmed");
                    }
                } catch (Exception replayFailure) {
                    channel.basicNack(response.getEnvelope().getDeliveryTag(), false, true);
                    throw new IllegalStateException("Replay stopped: " + replayFailure.getMessage(), replayFailure);
                }
                channel.basicAck(response.getEnvelope().getDeliveryTag(), false);
                count++;
            }
            return count;
        });
        return replayed == null ? 0 : replayed;
    }

    private static Map<String, Object> describe(GetResponse response) {
        AMQP.BasicProperties properties = response.getProps();
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("messageId", properties.getMessageId());
        item.put("type", properties.getType());
        item.put("correlationId", properties.getCorrelationId());
        Map<String, Object> headers = properties.getHeaders() == null ? Map.of() : properties.getHeaders();
        for (String header : List.of("x-failure-reason", "x-failure-message", "x-attempts", "x-failed-at")) {
            Object value = headers.get(header);
            item.put(header, value == null ? null : value.toString());
        }
        item.put("payload", new String(response.getBody(), StandardCharsets.UTF_8));
        return item;
    }

    @Override
    public String transport() {
        return "rabbitmq";
    }
}
