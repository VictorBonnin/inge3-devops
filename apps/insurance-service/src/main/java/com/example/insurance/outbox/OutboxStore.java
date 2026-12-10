package com.example.insurance.outbox;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * MongoDB operations of the relay. Claiming uses findAndModify so that two
 * relay instances never publish the same row concurrently; an expired lease
 * makes a row claimable again after a crash.
 */
@Component
public class OutboxStore {

    private static final Duration MAX_BACKOFF = Duration.ofMinutes(1);

    private final MongoTemplate mongoTemplate;
    private final Duration lease;
    private final int maxAttempts;

    public OutboxStore(
            MongoTemplate mongoTemplate,
            @Value("${events.outbox.lease:30s}") Duration lease,
            @Value("${events.outbox.max-attempts:10}") int maxAttempts) {
        this.mongoTemplate = mongoTemplate;
        this.lease = lease;
        this.maxAttempts = maxAttempts;
    }

    public Optional<OutboxEvent> claimNext(Instant now) {
        Criteria due = Criteria.where("status").is(OutboxStatus.PENDING).and("nextAttemptAt").lte(now);
        Criteria abandoned = Criteria.where("status").is(OutboxStatus.PUBLISHING).and("leaseUntil").lt(now);
        Query query = new Query(new Criteria().orOperator(due, abandoned))
                .with(Sort.by(Sort.Order.asc("occurredAt"), Sort.Order.asc("_id")));
        Update claim = new Update()
                .set("status", OutboxStatus.PUBLISHING)
                .set("leaseUntil", now.plus(lease))
                .inc("attempts", 1);
        return Optional.ofNullable(mongoTemplate.findAndModify(
                query, claim, FindAndModifyOptions.options().returnNew(true), OutboxEvent.class));
    }

    public void markPublished(OutboxEvent event, Instant now) {
        mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(event.getId()).and("status").is(OutboxStatus.PUBLISHING)),
                new Update().set("status", OutboxStatus.PUBLISHED)
                        .set("publishedAt", now)
                        .unset("leaseUntil")
                        .unset("lastError"),
                OutboxEvent.class);
    }

    public OutboxStatus markFailed(OutboxEvent event, String error, Instant now) {
        OutboxStatus next = event.getAttempts() >= maxAttempts ? OutboxStatus.FAILED : OutboxStatus.PENDING;
        mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(event.getId()).and("status").is(OutboxStatus.PUBLISHING)),
                new Update().set("status", next)
                        .set("nextAttemptAt", now.plus(backoff(event.getAttempts())))
                        .set("lastError", truncate(error))
                        .unset("leaseUntil"),
                OutboxEvent.class);
        return next;
    }

    /** Operator action from the runbook: give a FAILED row a new chance. */
    public boolean retryFailed(String id, Instant now) {
        return mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(id).and("status").is(OutboxStatus.FAILED)),
                new Update().set("status", OutboxStatus.PENDING).set("attempts", 0).set("nextAttemptAt", now),
                OutboxEvent.class).getModifiedCount() == 1;
    }

    public Map<OutboxStatus, Long> countByStatus() {
        Map<OutboxStatus, Long> counts = new EnumMap<>(OutboxStatus.class);
        for (OutboxStatus status : OutboxStatus.values()) {
            counts.put(status, mongoTemplate.count(Query.query(Criteria.where("status").is(status)), OutboxEvent.class));
        }
        return counts;
    }

    public Optional<OutboxEvent> oldestUnpublished() {
        Query query = Query.query(Criteria.where("status").in(OutboxStatus.PENDING, OutboxStatus.PUBLISHING))
                .with(Sort.by(Sort.Order.asc("occurredAt"))).limit(1);
        return Optional.ofNullable(mongoTemplate.findOne(query, OutboxEvent.class));
    }

    static Duration backoff(int attempts) {
        long seconds = 1L << Math.min(Math.max(attempts, 1), 6);
        Duration delay = Duration.ofSeconds(seconds);
        return delay.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : delay;
    }

    private static String truncate(String error) {
        if (error == null) {
            return "unknown publication failure";
        }
        return error.length() > 500 ? error.substring(0, 500) : error;
    }
}
