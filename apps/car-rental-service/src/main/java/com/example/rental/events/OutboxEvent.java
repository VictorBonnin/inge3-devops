package com.example.rental.events;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

/**
 * One row per published representation. Every version of the same business
 * fact shares eventId, so consumers deduplicate the fact, while the row id
 * (eventId:vN) deduplicates the outbox itself.
 */
@Document(collection = "outbox_events")
public class OutboxEvent {

    @Id
    private String id;

    @Field("event_id")
    private String eventId;

    @Field("event_type")
    private String eventType;

    @Field("event_version")
    private int eventVersion;

    @Field("aggregate_type")
    private String aggregateType;

    @Field("aggregate_id")
    private String aggregateId;

    @Field("routing_key")
    private String routingKey;

    private String payload;

    @Field("correlation_id")
    private String correlationId;

    @Field("occurred_at")
    private Instant occurredAt;

    private OutboxStatus status;

    private int attempts;

    @Field("next_attempt_at")
    private Instant nextAttemptAt;

    @Field("lease_until")
    private Instant leaseUntil;

    @Field("published_at")
    private Instant publishedAt;

    @Field("last_error")
    private String lastError;

    protected OutboxEvent() {
    }

    public OutboxEvent(
            String eventId,
            String eventType,
            int eventVersion,
            String aggregateType,
            String aggregateId,
            String routingKey,
            String payload,
            String correlationId,
            Instant occurredAt) {
        this.id = eventId + ":v" + eventVersion;
        this.eventId = eventId;
        this.eventType = eventType;
        this.eventVersion = eventVersion;
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.routingKey = routingKey;
        this.payload = payload;
        this.correlationId = correlationId;
        this.occurredAt = occurredAt;
        this.status = OutboxStatus.PENDING;
        this.nextAttemptAt = occurredAt;
    }

    public String getId() {
        return id;
    }

    public String getEventId() {
        return eventId;
    }

    public String getEventType() {
        return eventType;
    }

    public int getEventVersion() {
        return eventVersion;
    }

    public String getAggregateType() {
        return aggregateType;
    }

    public String getAggregateId() {
        return aggregateId;
    }

    public String getRoutingKey() {
        return routingKey;
    }

    public String getPayload() {
        return payload;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public OutboxStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public Instant getLeaseUntil() {
        return leaseUntil;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public String getLastError() {
        return lastError;
    }
}
