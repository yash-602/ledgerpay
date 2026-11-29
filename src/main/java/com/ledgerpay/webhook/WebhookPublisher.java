package com.ledgerpay.webhook;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerpay.trace.Trace;
import com.ledgerpay.trace.Trace.Stage;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Transactional outbox: instead of calling the merchant's URL in the middle of a
 * payment (slow, and lost if we crash right after committing), we INSERT a
 * delivery row in the same transaction as the payment change.
 *
 *   - payment commits  -> the event is guaranteed to be recorded
 *   - payment rolls back -> the event disappears with it
 *
 * Propagation.MANDATORY makes it impossible to call this outside a transaction.
 */
@Component
public class WebhookPublisher {

    private final WebhookEndpointRepository endpoints;
    private final WebhookDeliveryRepository deliveries;
    private final ObjectMapper json;

    public WebhookPublisher(WebhookEndpointRepository endpoints, WebhookDeliveryRepository deliveries, ObjectMapper json) {
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(UUID accountId, String eventType, Object data) {
        var targets = endpoints.findByAccountIdAndActiveTrue(accountId);
        if (targets.isEmpty()) {
            Trace.step(Stage.OUTBOX, "No webhook endpoint registered", "Nothing to queue for " + eventType + ".");
            return;
        }
        Trace.step(Stage.OUTBOX, "Webhook event queued: " + eventType,
                "Written to the webhook_deliveries outbox in this same transaction. A background dispatcher sends it after "
                        + "commit; if the transaction rolls back, the event disappears with it.",
                Trace.data("eventType", eventType, "endpoints", targets.size()));

        UUID eventId = UUID.randomUUID();
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("id", eventId);
        event.put("type", eventType);
        event.put("createdAt", Instant.now());
        event.put("data", data);

        String payload;
        try {
            payload = json.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize webhook event", e);
        }

        for (WebhookEndpoint endpoint : targets) {
            deliveries.save(new WebhookDelivery(endpoint.getId(), eventId, eventType, payload));
        }
    }
}
