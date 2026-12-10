package com.example.rental.booking;

import java.util.List;

import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.example.rental.events.OutboxEvent;

/**
 * One local MongoDB transaction: the rental document and its outbox rows are
 * committed together or not at all. This closes the dual-write gap between
 * the database and the broker (EDA Lab 06).
 */
@Component
public class RentalWriter {

    private final MongoTemplate mongoTemplate;

    public RentalWriter(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Transactional
    public Rental insertWithOutbox(Rental rental, List<OutboxEvent> events) {
        Rental saved = mongoTemplate.insert(rental);
        events.forEach(mongoTemplate::insert);
        return saved;
    }
}
