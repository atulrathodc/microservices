package com.ecommerce.events;

import java.time.Instant;
import java.util.UUID;

public record EventEnvelope(
        String eventId,
        String aggregateId,
        String aggregateType,
        String eventType,
        long version,
        Instant occurredAt,
        String payload
) {
    public static EventEnvelope of(String aggregateId, String aggregateType, String eventType, long version, String payload) {
        return new EventEnvelope(
                UUID.randomUUID().toString(),
                aggregateId,
                aggregateType,
                eventType,
                version,
                Instant.now(),
                payload
        );
    }
}
