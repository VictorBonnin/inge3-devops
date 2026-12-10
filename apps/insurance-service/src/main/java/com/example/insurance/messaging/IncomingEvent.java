package com.example.insurance.messaging;

import java.math.BigDecimal;
import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;

/** Envelope fields read by every consumer before the business payload. */
public record IncomingEvent(
        String raw,
        JsonNode body,
        String eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        String correlationId) {

    public String text(String pointer) {
        JsonNode value = body.at(pointer);
        if (value.isMissingNode() || value.isNull() || !value.isValueNode() || value.asText().isBlank()) {
            throw new PermanentEventException("INVALID_PAYLOAD", "Missing field " + pointer);
        }
        return value.asText();
    }

    public int integer(String pointer) {
        JsonNode value = body.at(pointer);
        if (!value.isIntegralNumber()) {
            throw new PermanentEventException("INVALID_PAYLOAD", "Missing integer " + pointer);
        }
        return value.asInt();
    }

    public BigDecimal decimal(String pointer) {
        JsonNode value = body.at(pointer);
        if (!value.isNumber()) {
            throw new PermanentEventException("INVALID_PAYLOAD", "Missing number " + pointer);
        }
        return value.decimalValue();
    }
}
