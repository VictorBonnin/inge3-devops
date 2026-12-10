package com.example.rental.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;

class PublishersTest {

    private static OutboxEvent event() {
        return new OutboxEvent("0f8d7a52-6a43-4f53-9a8e-1d2f3c4b5a60", "RentalConfirmed", 2, "Rental",
                "RENT-42AB", "rental.confirmed.v2", "{\"eventVersion\":2}", "corr-42",
                Instant.parse("2026-12-10T09:00:00Z"));
    }

    @Test
    void rabbitMessageIsPersistentAndCarriesIdentityAndCorrelation() {
        Message message = RabbitEventPublisher.toMessage(event());

        assertEquals(MessageDeliveryMode.PERSISTENT, message.getMessageProperties().getDeliveryMode());
        assertEquals("0f8d7a52-6a43-4f53-9a8e-1d2f3c4b5a60", message.getMessageProperties().getMessageId());
        assertEquals("RentalConfirmed", message.getMessageProperties().getType());
        assertEquals("corr-42", message.getMessageProperties().getCorrelationId());
        assertEquals(2, (Integer) message.getMessageProperties().getHeader("event-version"));
        assertEquals("{\"eventVersion\":2}", new String(message.getBody(), StandardCharsets.UTF_8));
    }

    @Test
    void rabbitPublicationSucceedsOnPositiveConfirm() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        doAnswer(invocation -> {
            CorrelationData data = invocation.getArgument(3);
            data.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(template).send(eq("rental.events"), eq("rental.confirmed.v2"), any(Message.class), any());

        new RabbitEventPublisher(template, "rental.events", 1000).publish(event());

        verify(template).send(eq("rental.events"), eq("rental.confirmed.v2"), any(Message.class), any());
    }

    @Test
    void rabbitNackIsAFailure() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        doAnswer(invocation -> {
            CorrelationData data = invocation.getArgument(3);
            data.getFuture().complete(new CorrelationData.Confirm(false, "disk alarm"));
            return null;
        }).when(template).send(any(String.class), any(String.class), any(Message.class), any());

        assertThrows(PublicationException.class,
                () -> new RabbitEventPublisher(template, "rental.events", 1000).publish(event()));
    }

    @Test
    void unroutableMessageIsAFailureEvenWhenConfirmed() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        doAnswer(invocation -> {
            CorrelationData data = invocation.getArgument(3);
            Message message = invocation.getArgument(2);
            data.setReturned(new ReturnedMessage(message, 312, "NO_ROUTE", "rental.events", "rental.confirmed.v2"));
            data.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(template).send(any(String.class), any(String.class), any(Message.class), any());

        PublicationException error = assertThrows(PublicationException.class,
                () -> new RabbitEventPublisher(template, "rental.events", 1000).publish(event()));
        assertEquals("Unroutable rental.confirmed.v2: NO_ROUTE", error.getMessage());
    }

    @Test
    void missingConfirmTimesOut() {
        RabbitTemplate template = mock(RabbitTemplate.class);

        assertThrows(PublicationException.class,
                () -> new RabbitEventPublisher(template, "rental.events", 50).publish(event()));
    }

    @Test
    void redisRoutesAreParsedFromConfiguration() {
        var routes = RedisListsEventPublisher.parseRoutes(
                "rental.confirmed.v1=events:rental-query:ready; rental.confirmed.v2=a:ready, b:ready");

        assertEquals(List.of("events:rental-query:ready"), routes.get("rental.confirmed.v1"));
        assertEquals(List.of("a:ready", "b:ready"), routes.get("rental.confirmed.v2"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisFanOutAppendsToEverySubscriberListInOneScript() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(eq(RedisListsEventPublisher.FAN_OUT), any(List.class), any(Object[].class)))
                .thenReturn(2L);
        RedisListsEventPublisher publisher = new RedisListsEventPublisher(redis, "rental.confirmed.v2=a:ready,b:ready");

        publisher.publish(event());

        verify(redis).execute(eq(RedisListsEventPublisher.FAN_OUT), eq(List.of("a:ready", "b:ready")),
                eq("{\"eventVersion\":2}"));
    }

    @Test
    void redisPublicationWithoutSubscriberFails() {
        RedisListsEventPublisher publisher = new RedisListsEventPublisher(mock(StringRedisTemplate.class), "");

        assertThrows(PublicationException.class, () -> publisher.publish(event()));
    }
}
