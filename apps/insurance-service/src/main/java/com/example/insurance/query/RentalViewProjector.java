package com.example.insurance.query;

import java.time.Clock;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.example.insurance.messaging.EventHandler;
import com.example.insurance.messaging.HandlingOutcome;
import com.example.insurance.messaging.IncomingEvent;

/**
 * Subscription "rental-query": RentalConfirmed V1/V2 and the two insurance
 * facts. Archive insert + view update are one MongoDB transaction, so a
 * redelivered eventId is detected and produces no second effect.
 */
@Component
public class RentalViewProjector implements EventHandler {

    private final MongoTemplate mongoTemplate;
    private final RentalViewRepository views;
    private final Clock clock;

    public RentalViewProjector(MongoTemplate mongoTemplate, RentalViewRepository views, Clock clock) {
        this.mongoTemplate = mongoTemplate;
        this.views = views;
        this.clock = clock;
    }

    @Override
    public String consumer() {
        return "rental-query";
    }

    @Override
    public boolean supports(String eventType, int eventVersion) {
        return RentalViewProjection.supports(eventType, eventVersion);
    }

    @Override
    @Transactional
    public HandlingOutcome handle(IncomingEvent event) {
        if (mongoTemplate.exists(
                Query.query(
                        Criteria.where("_id").is(event.eventId())),
                ProjectionArchiveEntry.class)) {
            return HandlingOutcome.DUPLICATE;
        }
        String rentalId = RentalViewProjection.rentalIdOf(event);
        RentalView view = views.findById(rentalId).orElseGet(() -> new RentalView(rentalId));
        RentalViewProjection.apply(view, event);
        try {
            mongoTemplate.insert(new ProjectionArchiveEntry(event.eventId(), event.eventType(), event.eventVersion(),
                    rentalId, event.occurredAt(), event.raw(), clock.instant()));
        } catch (DuplicateKeyException concurrentDuplicate) {
            return HandlingOutcome.DUPLICATE;
        }
        views.save(view);
        return HandlingOutcome.APPLIED;
    }
}
