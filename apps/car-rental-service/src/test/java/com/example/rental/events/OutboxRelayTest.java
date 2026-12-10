package com.example.rental.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class OutboxRelayTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T09:00:00Z"), ZoneOffset.UTC);
    private OutboxStore store;
    private EventPublisher publisher;

    @BeforeEach
    void setUp() {
        store = mock(OutboxStore.class);
        publisher = mock(EventPublisher.class);
        when(publisher.enabled()).thenReturn(true);
        when(publisher.transport()).thenReturn("test");
    }

    private OutboxRelay relay() {
        return new OutboxRelay(store, publisher, clock, new SimpleMeterRegistry(), true, 10);
    }

    private static OutboxEvent event(String id) {
        return new OutboxEvent(id, "RentalConfirmed", 1, "Rental", "RENT-0001", "rental.confirmed.v1",
                "{}", "corr", Instant.parse("2026-12-10T08:59:00Z"));
    }

    @Test
    void marksRowsPublishedOnlyAfterTheTransportConfirmed() {
        OutboxEvent first = event("e1");
        OutboxEvent second = event("e2");
        when(store.claimNext(any())).thenReturn(Optional.of(first), Optional.of(second), Optional.empty());

        relay().publishPending();

        verify(publisher).publish(first);
        verify(publisher).publish(second);
        verify(store).markPublished(eq(first), any());
        verify(store).markPublished(eq(second), any());
        verify(store, never()).markFailed(any(), anyString(), any());
    }

    @Test
    void failedPublicationKeepsTheRowForRetryAndStopsTheBatch() {
        OutboxEvent first = event("e1");
        when(store.claimNext(any())).thenReturn(Optional.of(first), Optional.of(event("e2")));
        doThrow(new PublicationException("broker down")).when(publisher).publish(first);
        when(store.markFailed(any(), anyString(), any())).thenReturn(OutboxStatus.PENDING);

        relay().publishPending();

        verify(store).markFailed(eq(first), eq("broker down"), any());
        verify(store, never()).markPublished(any(), any());
        verify(store, times(1)).claimNext(any());
    }

    @Test
    void unavailableDatabasePausesTheRelayWithoutThrowing() {
        when(store.claimNext(any())).thenThrow(new IllegalStateException("no primary"));

        relay().publishPending();

        verify(publisher, never()).publish(any());
    }

    @Test
    void disabledTransportLeavesRowsPending() {
        when(publisher.enabled()).thenReturn(false);

        relay().publishPending();

        verify(store, never()).claimNext(any());
    }

    @Test
    void backoffGrowsExponentiallyAndIsCapped() {
        assertEquals(2, OutboxStore.backoff(1).toSeconds());
        assertEquals(8, OutboxStore.backoff(3).toSeconds());
        assertEquals(60, OutboxStore.backoff(10).toSeconds());
    }
}
