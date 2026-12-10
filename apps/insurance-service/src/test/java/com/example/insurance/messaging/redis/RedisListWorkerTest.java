package com.example.insurance.messaging.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.data.redis.connection.RedisListCommands.Direction;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.example.insurance.TestEvents;
import com.example.insurance.messaging.ConsumerMetrics;
import com.example.insurance.messaging.EventHandler;
import com.example.insurance.messaging.EventProcessor;
import com.example.insurance.messaging.HandlingOutcome;
import com.example.insurance.messaging.PermanentEventException;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class RedisListWorkerTest {

    private static final String READY = "events:insurance-service:ready";
    private static final String PROCESSING = "events:insurance-service:processing";

    private StringRedisTemplate redis;
    private ListOperations<String, String> lists;
    private HashOperations<String, Object, Object> hashes;
    private EventProcessor processor;
    private EventHandler handler;
    private RedisListWorker worker;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        lists = mock(ListOperations.class);
        hashes = mock(HashOperations.class);
        when(redis.opsForList()).thenReturn(lists);
        when(redis.opsForHash()).thenReturn(hashes);
        processor = mock(EventProcessor.class);
        handler = mock(EventHandler.class);
        worker = new RedisListWorker("insurance", "events:insurance-service", redis, processor, handler,
                new ConsumerMetrics(new SimpleMeterRegistry()), TestEvents.MAPPER,
                Clock.fixed(Instant.parse("2026-12-10T09:00:00Z"), ZoneOffset.UTC), 3);
    }

    @Test
    void emptyReadyListIsNotAnError() {
        assertFalse(worker.pollOnce());
        verify(processor, never()).process(anyString(), any(), anyString());
    }

    @Test
    void movesAtomicallyFromReadyLeftToProcessingRightThenAcknowledgesAfterSuccess() {
        when(lists.move(READY, Direction.LEFT, PROCESSING, Direction.RIGHT)).thenReturn("event-a");
        when(processor.process("event-a", handler, "redis-lists")).thenReturn(HandlingOutcome.APPLIED);
        when(lists.remove(PROCESSING, 1, "event-a")).thenReturn(1L);

        assertTrue(worker.pollOnce());

        InOrder order = inOrder(lists, processor);
        order.verify(lists).move(READY, Direction.LEFT, PROCESSING, Direction.RIGHT);
        order.verify(processor).process("event-a", handler, "redis-lists");
        order.verify(lists).remove(PROCESSING, 1, "event-a");
    }

    @Test
    void failedProcessingLeavesTheEventInProcessing() {
        when(lists.move(READY, Direction.LEFT, PROCESSING, Direction.RIGHT)).thenReturn("event-a");
        when(processor.process(anyString(), any(), anyString())).thenThrow(new IllegalStateException("boom"));
        when(hashes.increment(eq("events:insurance-service:attempts"), anyString(), eq(1L))).thenReturn(1L);

        worker.pollOnce();

        verify(lists, never()).remove(anyString(), any(Long.class), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void poisonEventIsMovedToTheDeadLetterListInOneScript() {
        when(lists.move(READY, Direction.LEFT, PROCESSING, Direction.RIGHT)).thenReturn("{bad");
        when(processor.process(anyString(), any(), anyString()))
                .thenThrow(new PermanentEventException("MALFORMED_JSON", "bad"));

        worker.pollOnce();

        verify(redis).execute(eq(RedisListWorker.MOVE_TO_DEAD_LETTER),
                eq(List.of(PROCESSING, "events:insurance-service:dead-letter", "events:insurance-service:attempts")),
                eq("{bad"), anyString(), eq(RedisListWorker.fingerprint("{bad")));
        verify(lists, never()).remove(anyString(), any(Long.class), any());
    }

    @Test
    void recoveryMovesProcessingRightToReadyLeftUntilEmpty() {
        when(lists.move(PROCESSING, Direction.RIGHT, READY, Direction.LEFT)).thenReturn("c", "b", "a", null);

        assertEquals(3, worker.recover());
    }
}
