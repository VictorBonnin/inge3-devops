package com.example.insurance.query;

import com.example.insurance.insurance.RentalFacts;
import com.example.insurance.messaging.IncomingEvent;
import com.example.insurance.messaging.PermanentEventException;

/** Pure projection function, shared by live consumption and rebuild. */
public final class RentalViewProjection {

    public static final String PROPOSED = "InsuranceOfferProposed";
    public static final String ACCEPTED = "InsuranceOfferAccepted";

    private RentalViewProjection() {
    }

    public static boolean supports(String eventType, int eventVersion) {
        return RentalFacts.supports(eventType, eventVersion)
                || (PROPOSED.equals(eventType) && eventVersion == 1)
                || (ACCEPTED.equals(eventType) && eventVersion == 1);
    }

    public static String rentalIdOf(IncomingEvent event) {
        return event.text("/rentalId");
    }

    public static void apply(RentalView view, IncomingEvent event) {
        if (RentalFacts.supports(event.eventType(), event.eventVersion())) {
            RentalFacts facts = RentalFacts.from(event);
            view.applyRental(facts.customerId(), facts.plateNumber(), facts.brand(), facts.category(),
                    facts.days(), facts.startDate(), facts.endDate(), facts.totalPrice(), facts.currency(),
                    facts.eventVersion() >= 2 ? facts.options() : null);
        } else if (PROPOSED.equals(event.eventType()) || ACCEPTED.equals(event.eventType())) {
            view.applyInsurance(
                    PROPOSED.equals(event.eventType()) ? "PROPOSED" : "ACCEPTED",
                    event.text("/plateNumber"),
                    event.decimal("/dailyPremium"),
                    event.decimal("/totalPremium"),
                    event.text("/currency"));
        } else {
            throw new PermanentEventException("UNSUPPORTED_CONTRACT", event.eventType() + " v" + event.eventVersion());
        }
        view.recordEvent(event.eventId(), event.occurredAt());
    }
}
