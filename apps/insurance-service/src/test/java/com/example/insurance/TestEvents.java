package com.example.insurance;

import java.io.IOException;
import java.nio.file.Files;

import com.example.insurance.messaging.EventParser;
import com.example.insurance.messaging.IncomingEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Builds events from the published contract examples. */
public final class TestEvents {

    public static final ObjectMapper MAPPER = new ObjectMapper();
    public static final EventParser PARSER = new EventParser(MAPPER);

    private TestEvents() {
    }

    public static ObjectNode example(String relativePath) {
        try {
            return (ObjectNode) MAPPER.readTree(Files.readString(ContractSchemas.contracts().resolve(relativePath)));
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    public static ObjectNode rentalConfirmedV1() {
        return example("events/rental-confirmed/v1/examples/rental-confirmed.json");
    }

    public static ObjectNode rentalConfirmedV2() {
        return example("events/rental-confirmed/v2/examples/rental-confirmed.json");
    }

    public static ObjectNode proposed() {
        return example("events/insurance-offer-proposed/v1/examples/insurance-offer-proposed.json");
    }

    public static ObjectNode accepted() {
        return example("events/insurance-offer-accepted/v1/examples/insurance-offer-accepted.json");
    }

    public static IncomingEvent parse(ObjectNode node) {
        return PARSER.parse(node.toString());
    }
}
