package com.example.rental.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.stereotype.Component;

import com.example.rental.booking.Rental;
import com.example.rental.events.OutboxEvent;

/**
 * Declares every index explicitly, with a stable name, so that the access
 * patterns and integrity rules are reviewable in one place.
 */
@Component
@ConditionalOnProperty(name = "app.mongo.ensure-indexes", havingValue = "true", matchIfMissing = true)
public class MongoIndexInitializer implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(MongoIndexInitializer.class);

    private final MongoTemplate mongoTemplate;

    public MongoIndexInitializer(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        IndexOperations rentals = mongoTemplate.indexOps(Rental.class);
        // Business identity: the unique index is the final concurrency guard.
        rentals.ensureIndex(new Index().on("rental_id", Direction.ASC)
                .unique().named("ux_rentals_rental_id"));
        // "Active rentals for one customer, newest first".
        rentals.ensureIndex(new Index().on("customer_id", Direction.ASC)
                .on("status", Direction.ASC).on("created_at", Direction.DESC)
                .named("ix_rentals_customer_status_created"));
        // "Active rentals by vehicle category".
        rentals.ensureIndex(new Index().on("status", Direction.ASC)
                .on("vehicle.category", Direction.ASC)
                .named("ix_rentals_status_category"));
        // Invariant: a plate can belong to at most one ACTIVE rental.
        rentals.ensureIndex(new Index().on("vehicle.plate_number", Direction.ASC)
                .unique()
                .partial(PartialIndexFilter.of(Criteria.where("status").is("ACTIVE")))
                .named("ux_rentals_active_plate"));

        IndexOperations outbox = mongoTemplate.indexOps(OutboxEvent.class);
        outbox.ensureIndex(new Index().on("status", Direction.ASC)
                .on("next_attempt_at", Direction.ASC)
                .named("ix_outbox_status_next_attempt"));
        outbox.ensureIndex(new Index().on("aggregate_id", Direction.ASC)
                .named("ix_outbox_aggregate"));
        LOGGER.info("MongoDB indexes ensured for rentals and outbox_events");
    }
}
