package com.example.insurance.query;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import com.example.insurance.messaging.ConsumerControl;
import com.example.insurance.messaging.EventParser;
import com.example.insurance.messaging.IncomingEvent;
import com.mongodb.MongoNamespace;
import com.mongodb.client.model.RenameCollectionOptions;

/**
 * Rebuild runbook (NoSQL Lab 13, EDA Lab 02): pause the consumer, replay the
 * archive in occurrence order into rental_views_rebuild, then atomically
 * rename it over rental_views. Readers never see a half-built collection.
 */
@Service
public class ProjectionRebuildService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProjectionRebuildService.class);
    static final String STAGING = "rental_views_rebuild";

    private final MongoTemplate mongoTemplate;
    private final EventParser parser;
    private final ObjectProvider<ConsumerControl> consumers;

    public ProjectionRebuildService(
            MongoTemplate mongoTemplate, EventParser parser, ObjectProvider<ConsumerControl> consumers) {
        this.mongoTemplate = mongoTemplate;
        this.parser = parser;
        this.consumers = consumers;
    }

    public Map<String, Object> rebuild() {
        ConsumerControl control = consumers.getIfAvailable();
        if (control != null) {
            control.pause("rental-query");
        }
        try {
            Map<String, RentalView> rebuilt = new LinkedHashMap<>();
            long events = 0;
            Query ordered = new Query().with(Sort.by(Sort.Order.asc("occurredAt"), Sort.Order.asc("_id")));
            try (Stream<ProjectionArchiveEntry> archive = mongoTemplate.stream(ordered, ProjectionArchiveEntry.class)) {
                for (ProjectionArchiveEntry entry : (Iterable<ProjectionArchiveEntry>) archive::iterator) {
                    IncomingEvent event = parser.parse(entry.payload());
                    RentalViewProjection.apply(rebuilt.computeIfAbsent(entry.rentalId(), RentalView::new), event);
                    events++;
                }
            }
            mongoTemplate.dropCollection(STAGING);
            mongoTemplate.createCollection(STAGING);
            // The rename keeps the staging indexes, so they are declared before the swap.
            mongoTemplate.indexOps(STAGING).ensureIndex(new Index().on("customer_id", Direction.ASC)
                    .on("last_event_at", Direction.DESC).named("ix_views_customer_last_event"));
            if (!rebuilt.isEmpty()) {
                mongoTemplate.insert(rebuilt.values(), STAGING);
            }
            mongoTemplate.getCollection(STAGING).renameCollection(
                    new MongoNamespace(mongoTemplate.getDb().getName(), RentalView.COLLECTION),
                    new RenameCollectionOptions().dropTarget(true));
            LOGGER.warn("rental_views rebuilt from {} archived event(s) into {} view(s)", events, rebuilt.size());
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("archivedEvents", events);
            report.put("views", rebuilt.size());
            return report;
        } finally {
            if (control != null) {
                control.resume("rental-query");
            }
        }
    }
}
