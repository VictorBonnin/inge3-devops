package com.example.insurance.query;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

/**
 * Every fact applied to the read model, stored verbatim. _id = eventId gives
 * idempotence; the archive is the rebuild source of the projection (it is not
 * the event store of the Rental or Insurance aggregates). No TTL: deleting an
 * entry makes the projection impossible to rebuild.
 */
@Document(collection = "projection_events")
public record ProjectionArchiveEntry(
        @Id String eventId,
        @Field("event_type") String eventType,
        @Field("event_version") int eventVersion,
        @Field("rental_id") String rentalId,
        @Field("occurred_at") Instant occurredAt,
        String payload,
        @Field("archived_at") Instant archivedAt) {
}
