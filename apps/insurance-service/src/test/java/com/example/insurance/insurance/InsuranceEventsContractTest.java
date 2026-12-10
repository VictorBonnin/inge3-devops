package com.example.insurance.insurance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;

import com.example.insurance.ContractSchemas;
import com.example.insurance.TestEvents;
import com.example.insurance.messaging.HandlingOutcome;
import com.example.insurance.outbox.OutboxEvent;

class InsuranceEventsContractTest {

    private final InsuranceEventFactory factory = new InsuranceEventFactory(TestEvents.MAPPER);

    private InsuranceOffer offer() {
        RentalFacts facts = RentalFacts.from(TestEvents.parse(TestEvents.rentalConfirmedV2()));
        return InsuranceOffer.propose(facts,
                new PremiumCalculator.Premium(new BigDecimal("5.00"), new BigDecimal("15.00")),
                UUID.randomUUID().toString(), Instant.parse("2026-12-10T09:00:02Z"));
    }

    @Test
    void proposedEventMatchesItsSchema() throws Exception {
        OutboxEvent event = factory.proposed(offer());

        assertEquals("insurance.offer-proposed.v1", event.getRoutingKey());
        var violations = ContractSchemas.validate("events/insurance-offer-proposed/v1/schema.json",
                TestEvents.MAPPER.readTree(event.getPayload()));
        assertTrue(violations.isEmpty(), violations::toString);
    }

    @Test
    void publishedInsuranceExamplesRemainValid() throws Exception {
        for (String kind : List.of("proposed", "accepted")) {
            String folder = "events/insurance-offer-" + kind + "/v1";
            var violations = ContractSchemas.validate(folder + "/schema.json",
                    TestEvents.example(folder + "/examples/insurance-offer-" + kind + ".json"));
            assertTrue(violations.isEmpty(), () -> folder + violations);
        }
    }

    @Test
    void handlerTurnsAConcurrentDuplicateIntoAnAcknowledgedDuplicate() {
        InsuranceOfferService service = mock(InsuranceOfferService.class);
        when(service.proposeFor(any())).thenThrow(new DuplicateKeyException("ux_offers_source_event_id"));

        HandlingOutcome outcome = new RentalConfirmedHandler(service, new FailureInjection("", 0, ""))
                .handle(TestEvents.parse(TestEvents.rentalConfirmedV1()));

        assertEquals(HandlingOutcome.DUPLICATE, outcome);
    }

    @Test
    void knownFactIsNotInsertedTwice() {
        InsuranceOfferRepository repository = mock(InsuranceOfferRepository.class);
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(repository.existsBySourceEventId("0f8d7a52-6a43-4f53-9a8e-1d2f3c4b5a60")).thenReturn(true);
        InsuranceOfferService service = new InsuranceOfferService(repository, mongo,
                new PremiumCalculator(new BigDecimal("0.10"), new BigDecimal("5"), new BigDecimal("2")),
                factory, Clock.fixed(Instant.parse("2026-12-10T09:00:00Z"), ZoneOffset.UTC));

        HandlingOutcome outcome = service.proposeFor(
                RentalFacts.from(TestEvents.parse(TestEvents.rentalConfirmedV1())));

        assertEquals(HandlingOutcome.DUPLICATE, outcome);
        verify(mongo, never()).insert(any(Object.class));
    }

    @Test
    void newFactInsertsTheOfferAndItsOutboxRow() {
        InsuranceOfferRepository repository = mock(InsuranceOfferRepository.class);
        MongoTemplate mongo = mock(MongoTemplate.class);
        InsuranceOfferService service = new InsuranceOfferService(repository, mongo,
                new PremiumCalculator(new BigDecimal("0.10"), new BigDecimal("5"), new BigDecimal("2")),
                factory, Clock.fixed(Instant.parse("2026-12-10T09:00:00Z"), ZoneOffset.UTC));

        assertEquals(HandlingOutcome.APPLIED, service.proposeFor(
                RentalFacts.from(TestEvents.parse(TestEvents.rentalConfirmedV2()))));

        verify(mongo).insert(any(InsuranceOffer.class));
        verify(mongo).insert(any(OutboxEvent.class));
    }
}
