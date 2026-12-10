package com.example.insurance.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.stereotype.Component;

import com.example.insurance.insurance.InsuranceOffer;
import com.example.insurance.outbox.OutboxEvent;
import com.example.insurance.query.ProjectionArchiveEntry;
import com.example.insurance.query.RentalView;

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
        IndexOperations offers = mongoTemplate.indexOps(InsuranceOffer.class);
        // Business invariant: one offer per rental.
        offers.ensureIndex(new Index().on("rental_id", Direction.ASC).unique().named("ux_offers_rental_id"));
        // Idempotence key: one offer per RentalConfirmed fact.
        offers.ensureIndex(new Index().on("source_event_id", Direction.ASC).unique()
                .named("ux_offers_source_event_id"));
        offers.ensureIndex(new Index().on("status", Direction.ASC).on("created_at", Direction.DESC)
                .named("ix_offers_status_created"));

        IndexOperations outbox = mongoTemplate.indexOps(OutboxEvent.class);
        outbox.ensureIndex(new Index().on("status", Direction.ASC).on("next_attempt_at", Direction.ASC)
                .named("ix_outbox_status_next_attempt"));

        mongoTemplate.indexOps(RentalView.class).ensureIndex(new Index().on("customer_id", Direction.ASC)
                .on("last_event_at", Direction.DESC).named("ix_views_customer_last_event"));
        mongoTemplate.indexOps(ProjectionArchiveEntry.class).ensureIndex(new Index()
                .on("occurred_at", Direction.ASC).named("ix_archive_occurred_at"));
        LOGGER.info("MongoDB indexes ensured for insurance_offers, outbox_events, rental_views, projection_events");
    }
}
