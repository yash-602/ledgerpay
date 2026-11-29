package com.ledgerpay.webhook;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * One event to deliver to one endpoint. This table is the "outbox": rows are
 * written in the same transaction as the business change, and a background
 * dispatcher sends them afterwards.
 */
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "endpoint_id", nullable = false)
    private UUID endpointId;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(nullable = false, length = 20000)
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private DeliveryStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "last_response_status")
    private Integer lastResponseStatus;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(nullable = false)
    private Instant createdAt;

    protected WebhookDelivery() {
    }

    WebhookDelivery(UUID endpointId, UUID eventId, String eventType, String payload) {
        this.endpointId = endpointId;
        this.eventId = eventId;
        this.eventType = eventType;
        this.payload = payload;
        this.status = DeliveryStatus.PENDING;
        this.attempts = 0;
        // Databases store microseconds and round the rest. Truncating here means the stored
        // value can never end up a fraction of a microsecond later than "now".
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        this.nextAttemptAt = this.createdAt;
    }

    void recordSuccess(Instant now, int responseStatus) {
        this.attempts++;
        this.status = DeliveryStatus.DELIVERED;
        this.lastAttemptAt = now;
        this.deliveredAt = now;
        this.lastResponseStatus = responseStatus;
        this.lastError = null;
    }

    void recordFailure(Instant now, Integer responseStatus, String error, int maxAttempts, Duration nextDelay) {
        this.attempts++;
        this.lastAttemptAt = now;
        this.lastResponseStatus = responseStatus;
        this.lastError = error == null ? null : (error.length() > 500 ? error.substring(0, 500) : error);
        if (attempts >= maxAttempts) {
            this.status = DeliveryStatus.FAILED;
        } else {
            this.nextAttemptAt = now.plus(nextDelay);
        }
    }

    void requeue() {
        this.status = DeliveryStatus.PENDING;
        this.attempts = 0;
        this.nextAttemptAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public UUID getId() {
        return id;
    }

    public UUID getEndpointId() {
        return endpointId;
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public DeliveryStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public Integer getLastResponseStatus() {
        return lastResponseStatus;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
