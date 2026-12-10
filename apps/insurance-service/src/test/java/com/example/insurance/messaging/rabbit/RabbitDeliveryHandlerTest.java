package com.example.insurance.messaging.rabbit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.OptimisticLockingFailureException;

import com.example.insurance.messaging.ConsumerMetrics;
import com.example.insurance.messaging.EventHandler;
import com.example.insurance.messaging.EventProcessor;
import com.example.insurance.messaging.HandlingOutcome;
import com.example.insurance.messaging.PermanentEventException;
import com.rabbitmq.client.Channel;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class RabbitDeliveryHandlerTest {

    private static final String QUEUE = "insurance-service.rental-events";

    private EventProcessor processor;
    private RabbitTemplate template;
    private Channel channel;
    private EventHandler handler;
    private RabbitDeliveryHandler delivery;

    @BeforeEach
    void setUp() {
        processor = mock(EventProcessor.class);
        template = mock(RabbitTemplate.class);
        channel = mock(Channel.class);
        handler = mock(EventHandler.class);
        when(handler.consumer()).thenReturn("insurance-service");
        delivery = new RabbitDeliveryHandler(processor, template, new ConsumerMetrics(new SimpleMeterRegistry()),
                Clock.fixed(Instant.parse("2026-12-10T09:00:00Z"), ZoneOffset.UTC),
                "events.dead-letter", 4, 1000, 1);
        doAnswer(invocation -> {
            CorrelationData data = invocation.getArgument(3);
            data.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(template).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
    }

    private static Message message(long previousRejections) {
        MessageProperties properties = new MessageProperties();
        properties.setDeliveryTag(7);
        properties.setMessageId("evt-1");
        if (previousRejections > 0) {
            properties.setHeader("x-death", List.of(
                    Map.of("queue", QUEUE + ".retry", "reason", "expired", "count", previousRejections),
                    Map.of("queue", QUEUE, "reason", "rejected", "count", previousRejections)));
        }
        return new Message("{}".getBytes(StandardCharsets.UTF_8), properties);
    }

    @Test
    void successIsAcknowledgedAfterProcessing() throws Exception {
        when(processor.process(anyString(), eq(handler), eq("rabbitmq"))).thenReturn(HandlingOutcome.APPLIED);

        delivery.handle(message(0), channel, QUEUE, handler);

        verify(channel).basicAck(7, false);
    }

    @Test
    void permanentErrorIsDeadLetteredThenAcknowledged() throws Exception {
        when(processor.process(anyString(), any(), anyString()))
                .thenThrow(new PermanentEventException("MALFORMED_JSON", "bad"));

        delivery.handle(message(0), channel, QUEUE, handler);

        ArgumentCaptor<Message> deadLetter = ArgumentCaptor.forClass(Message.class);
        verify(template).send(eq("events.dead-letter"), eq(QUEUE), deadLetter.capture(), any(CorrelationData.class));
        assertEquals("MALFORMED_JSON", deadLetter.getValue().getMessageProperties().getHeader("x-failure-reason"));
        verify(channel).basicAck(7, false);
        verify(channel, never()).basicReject(anyLong(), any(Boolean.class));
    }

    @Test
    void transientErrorGoesToTheDelayedRetryQueue() throws Exception {
        when(processor.process(anyString(), any(), anyString()))
                .thenThrow(new OptimisticLockingFailureException("concurrent update"));

        delivery.handle(message(1), channel, QUEUE, handler);

        verify(channel).basicReject(7, false);
        verify(template, never()).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
    }

    @Test
    void lastAttemptIsDeadLettered() throws Exception {
        when(processor.process(anyString(), any(), anyString()))
                .thenThrow(new OptimisticLockingFailureException("still failing"));

        delivery.handle(message(3), channel, QUEUE, handler);

        ArgumentCaptor<Message> deadLetter = ArgumentCaptor.forClass(Message.class);
        verify(template).send(eq("events.dead-letter"), eq(QUEUE), deadLetter.capture(), any(CorrelationData.class));
        assertEquals("MAX_ATTEMPTS_EXCEEDED", deadLetter.getValue().getMessageProperties().getHeader("x-failure-reason"));
        assertEquals(4L, (Long) deadLetter.getValue().getMessageProperties().getHeader("x-attempts"));
        verify(channel).basicAck(7, false);
    }

    @Test
    void dependencyOutageRequeuesWithoutConsumingAnAttempt() throws Exception {
        when(processor.process(anyString(), any(), anyString()))
                .thenThrow(new DataAccessResourceFailureException("MongoDB down"));

        delivery.handle(message(3), channel, QUEUE, handler);

        verify(channel).basicNack(7, false, true);
        verify(template, never()).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
    }

    @Test
    void unconfirmedDeadLetterIsNeverAcknowledged() throws Exception {
        when(processor.process(anyString(), any(), anyString()))
                .thenThrow(new PermanentEventException("INVALID_PAYLOAD", "bad"));
        doAnswer(invocation -> {
            CorrelationData data = invocation.getArgument(3);
            data.getFuture().complete(new CorrelationData.Confirm(false, "nack"));
            return null;
        }).when(template).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));

        delivery.handle(message(0), channel, QUEUE, handler);

        verify(channel, never()).basicAck(anyLong(), any(Boolean.class));
        verify(channel).basicReject(7, false);
    }

    @Test
    void attemptsAreCountedFromTheBrokerXDeathHeader() {
        assertEquals(0, RabbitDeliveryHandler.previousRejections(message(0), QUEUE));
        assertEquals(2, RabbitDeliveryHandler.previousRejections(message(2), QUEUE));
        assertEquals(0, RabbitDeliveryHandler.previousRejections(message(2), "other-queue"));
    }
}
