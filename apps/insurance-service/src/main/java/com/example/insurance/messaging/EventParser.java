package com.example.insurance.messaging;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;

@Component
public class EventParser {

    private final ObjectMapper objectMapper;

    public EventParser(ObjectMapper objectMapper) {
        // Monetary amounts must stay exact: never read JSON decimals as double.
        this.objectMapper = objectMapper.copy()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .configure(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES, false);
    }

    public IncomingEvent parse(String raw) {
        JsonNode body;
        try {
            body = objectMapper.readTree(raw);
        } catch (JsonProcessingException malformed) {
            throw new PermanentEventException("MALFORMED_JSON", "Invalid JSON: " + malformed.getOriginalMessage());
        }
        if (body == null || !body.isObject()) {
            throw new PermanentEventException("MALFORMED_JSON", "An event must be a JSON object");
        }
        String eventId = required(body, "eventId");
        try {
            UUID.fromString(eventId);
        } catch (IllegalArgumentException notUuid) {
            throw new PermanentEventException("INVALID_ENVELOPE", "eventId is not a UUID: " + eventId);
        }
        JsonNode version = body.path("eventVersion");
        if (!version.isIntegralNumber()) {
            throw new PermanentEventException("INVALID_ENVELOPE", "eventVersion must be an integer");
        }
        Instant occurredAt;
        try {
            occurredAt = Instant.parse(required(body, "occurredAt"));
        } catch (DateTimeParseException invalidDate) {
            throw new PermanentEventException("INVALID_ENVELOPE", "occurredAt is not an ISO-8601 instant");
        }
        JsonNode correlation = body.path("correlationId");
        return new IncomingEvent(
                raw,
                body,
                eventId,
                required(body, "eventType"),
                version.asInt(),
                occurredAt,
                correlation.isTextual() ? correlation.asText() : null);
    }

    private static String required(JsonNode body, String field) {
        JsonNode value = body.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new PermanentEventException("INVALID_ENVELOPE", "Missing envelope field " + field);
        }
        return value.asText();
    }
}
