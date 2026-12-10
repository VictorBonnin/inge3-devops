package com.example.insurance.insurance;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import com.example.insurance.messaging.EventHandler;
import com.example.insurance.messaging.HandlingOutcome;
import com.example.insurance.messaging.IncomingEvent;

/** Subscription "insurance-service": RentalConfirmed V1 and V2. */
@Component
public class RentalConfirmedHandler implements EventHandler {

    private final InsuranceOfferService offers;
    private final FailureInjection failureInjection;

    public RentalConfirmedHandler(InsuranceOfferService offers, FailureInjection failureInjection) {
        this.offers = offers;
        this.failureInjection = failureInjection;
    }

    @Override
    public String consumer() {
        return "insurance-service";
    }

    @Override
    public boolean supports(String eventType, int eventVersion) {
        return RentalFacts.supports(eventType, eventVersion);
    }

    @Override
    public HandlingOutcome handle(IncomingEvent event) {
        RentalFacts facts = RentalFacts.from(event);
        failureInjection.beforeHandling(facts.rentalId(), facts.eventId());
        try {
            return offers.proposeFor(facts);
        } catch (DuplicateKeyException concurrentDuplicate) {
            // Another delivery of the same fact committed first: the unique index decided.
            return HandlingOutcome.DUPLICATE;
        }
    }
}
