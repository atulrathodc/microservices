package com.ecommerce.payment.eventstore;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
        name = "payment_event_store",
        uniqueConstraints = @UniqueConstraint(columnNames = {"aggregateId", "version"})
)
public class PaymentEventEntity {

    @Id
    private String eventId;

    @Column(nullable = false)
    private String aggregateId;

    @Column(nullable = false)
    private String eventType;

    @Column(nullable = false)
    private long version;

    @Column(nullable = false)
    private Instant occurredAt;

    @Lob
    @Column(nullable = false, columnDefinition = "CLOB")
    private String payload;

    protected PaymentEventEntity() {}

    public PaymentEventEntity(String eventId, String aggregateId, String eventType, long version, Instant occurredAt, String payload) {
        this.eventId = eventId;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.version = version;
        this.occurredAt = occurredAt;
        this.payload = payload;
    }

    public String getEventId() { return eventId; }
    public String getAggregateId() { return aggregateId; }
    public String getEventType() { return eventType; }
    public long getVersion() { return version; }
    public Instant getOccurredAt() { return occurredAt; }
    public String getPayload() { return payload; }
}
