package com.example.insurance.insurance;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.insurance.messaging.HandlingOutcome;

/**
 * Every state change commits the offer and its outbox row in one MongoDB
 * transaction (replica set required). Unique indexes on rental_id and
 * source_event_id remain the final guard against concurrent duplicates.
 */
@Service
public class InsuranceOfferService {

    private final InsuranceOfferRepository repository;
    private final MongoTemplate mongoTemplate;
    private final PremiumCalculator premiumCalculator;
    private final InsuranceEventFactory eventFactory;
    private final Clock clock;

    public InsuranceOfferService(
            InsuranceOfferRepository repository,
            MongoTemplate mongoTemplate,
            PremiumCalculator premiumCalculator,
            InsuranceEventFactory eventFactory,
            Clock clock) {
        this.repository = repository;
        this.mongoTemplate = mongoTemplate;
        this.premiumCalculator = premiumCalculator;
        this.eventFactory = eventFactory;
        this.clock = clock;
    }

    @Transactional
    public HandlingOutcome proposeFor(RentalFacts facts) {
        // Same fact delivered twice (redelivery, replay, V1 + V2 of one eventId),
        // or a second fact for an insured rental: one business effect only.
        if (repository.existsBySourceEventId(facts.eventId()) || repository.existsByRentalId(facts.rentalId())) {
            return HandlingOutcome.DUPLICATE;
        }
        Instant now = clock.instant();
        InsuranceOffer offer = InsuranceOffer.propose(
                facts,
                premiumCalculator.calculate(facts.dailyRate(), facts.days(), facts.options()),
                UUID.randomUUID().toString(),
                now);
        mongoTemplate.insert(offer);
        mongoTemplate.insert(eventFactory.proposed(offer));
        return HandlingOutcome.APPLIED;
    }

    /**
     * PROPOSED -> ACCEPTED through a conditional findAndModify. Repeating the
     * command returns the accepted offer without a second event.
     */
    @Transactional
    public Optional<InsuranceOffer> accept(String rentalId, String correlationId) {
        Optional<InsuranceOffer> current = repository.findByRentalId(rentalId);
        if (current.isEmpty() || current.get().getStatus() == OfferStatus.ACCEPTED) {
            return current;
        }
        Instant now = clock.instant();
        InsuranceOffer accepted = mongoTemplate.findAndModify(
                Query.query(Criteria.where("rentalId").is(rentalId).and("status").is(OfferStatus.PROPOSED)),
                new Update()
                        .set("status", OfferStatus.ACCEPTED)
                        .set("acceptedEventId", UUID.randomUUID().toString())
                        .set("acceptedAt", now)
                        .set("updatedAt", now),
                FindAndModifyOptions.options().returnNew(true),
                InsuranceOffer.class);
        if (accepted == null) {
            return repository.findByRentalId(rentalId);
        }
        mongoTemplate.insert(eventFactory.accepted(accepted, correlationId));
        return Optional.of(accepted);
    }

    public Optional<InsuranceOffer> findByRentalId(String rentalId) {
        return repository.findByRentalId(rentalId);
    }
}
