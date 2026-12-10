package com.example.insurance.insurance;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import com.example.insurance.messaging.IncomingEvent;
import com.example.insurance.messaging.PermanentEventException;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Consumer-side model of a RentalConfirmed fact. Both published versions are
 * upcast to this record (tolerant reader); unknown fields are ignored and V1,
 * which carries no options, is read as "no option".
 */
public record RentalFacts(
        String eventId,
        int eventVersion,
        Instant occurredAt,
        String correlationId,
        String rentalId,
        String customerId,
        String plateNumber,
        String brand,
        String category,
        int days,
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal dailyRate,
        BigDecimal totalPrice,
        String currency,
        List<String> options) {

    public static final String EVENT_TYPE = "RentalConfirmed";

    public static boolean supports(String eventType, int eventVersion) {
        return EVENT_TYPE.equals(eventType) && (eventVersion == 1 || eventVersion == 2);
    }

    public static RentalFacts from(IncomingEvent event) {
        if (!supports(event.eventType(), event.eventVersion())) {
            throw new PermanentEventException("UNSUPPORTED_CONTRACT",
                    event.eventType() + " v" + event.eventVersion());
        }
        RentalFacts facts = event.eventVersion() == 1 ? fromV1(event) : fromV2(event);
        facts.validate();
        return facts;
    }

    private static RentalFacts fromV1(IncomingEvent e) {
        return new RentalFacts(e.eventId(), 1, e.occurredAt(), e.correlationId(),
                e.text("/rentalId"), e.text("/customerId"),
                e.text("/plateNumber"), e.text("/carBrand"), e.text("/carCategory"),
                e.integer("/days"), date(e, "/startDate"), date(e, "/endDate"),
                e.decimal("/dailyRate"), e.decimal("/totalPrice"), e.text("/currency"),
                List.of());
    }

    private static RentalFacts fromV2(IncomingEvent e) {
        List<String> options = new ArrayList<>();
        JsonNode array = e.body().path("options");
        if (!array.isArray()) {
            throw new PermanentEventException("INVALID_PAYLOAD", "options must be an array in V2");
        }
        array.forEach(option -> options.add(option.asText()));
        return new RentalFacts(e.eventId(), 2, e.occurredAt(), e.correlationId(),
                e.text("/rentalId"), e.text("/customerId"),
                e.text("/vehicle/plateNumber"), e.text("/vehicle/brand"), e.text("/vehicle/category"),
                e.integer("/period/days"), date(e, "/period/startDate"), date(e, "/period/endDate"),
                e.decimal("/price/dailyRate"), e.decimal("/price/total"), e.text("/price/currency"),
                List.copyOf(options));
    }

    private void validate() {
        if (days < 1) {
            throw new PermanentEventException("INVALID_PAYLOAD", "days must be >= 1");
        }
        if (dailyRate.signum() < 0 || totalPrice.signum() < 0) {
            throw new PermanentEventException("INVALID_PAYLOAD", "prices must be >= 0");
        }
        if (endDate.isBefore(startDate)) {
            throw new PermanentEventException("INVALID_PAYLOAD", "endDate is before startDate");
        }
    }

    private static LocalDate date(IncomingEvent event, String pointer) {
        try {
            return LocalDate.parse(event.text(pointer));
        } catch (DateTimeParseException invalid) {
            throw new PermanentEventException("INVALID_PAYLOAD", pointer + " is not an ISO date");
        }
    }
}
