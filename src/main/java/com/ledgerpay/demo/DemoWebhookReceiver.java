package com.ledgerpay.demo;

import com.ledgerpay.webhook.WebhookDispatcher;
import com.ledgerpay.webhook.WebhookEndpointRepository;
import com.ledgerpay.webhook.WebhookSigner;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Plays the role of a merchant's server, so the full webhook flow can be seen
 * end to end without deploying a second app. It verifies the signature exactly
 * the way a real merchant integration should.
 *
 * ?failTimes=N makes it answer HTTP 500 to the first N attempts of each event,
 * to demonstrate retries with backoff.
 */
@RestController
@RequestMapping("/demo/webhooks")
public class DemoWebhookReceiver {

    private static final int MAX_STORED = 300;
    private static final Duration TOLERANCE = Duration.ofMinutes(5);

    private final WebhookEndpointRepository endpoints;
    private final Deque<ReceivedEvent> received = new ConcurrentLinkedDeque<>();
    private final Map<String, Integer> failuresSoFar = new ConcurrentHashMap<>();

    public DemoWebhookReceiver(WebhookEndpointRepository endpoints) {
        this.endpoints = endpoints;
    }

    public record ReceivedEvent(Instant receivedAt, String eventType, String deliveryId, boolean signatureValid,
                                int respondedWith, String body) {
    }

    @PostMapping("/receive")
    public ResponseEntity<Map<String, Object>> receive(
            @RequestHeader(value = WebhookSigner.SIGNATURE_HEADER, required = false) String signature,
            @RequestHeader(value = WebhookDispatcher.EVENT_HEADER, required = false) String eventType,
            @RequestHeader(value = WebhookDispatcher.DELIVERY_HEADER, required = false) String deliveryId,
            @RequestHeader(value = WebhookDispatcher.ENDPOINT_HEADER, required = false) String endpointId,
            @RequestParam(defaultValue = "0") int failTimes,
            @RequestBody String body) {

        boolean valid = verify(endpointId, signature, body);
        int status;
        if (!valid) {
            status = 400;
        } else {
            int failures = failuresSoFar.merge(String.valueOf(deliveryId), 1, Integer::sum) - 1;
            status = failures < failTimes ? 500 : 200;
        }

        received.addFirst(new ReceivedEvent(Instant.now(), eventType, deliveryId, valid, status, body));
        while (received.size() > MAX_STORED) {
            received.pollLast();
        }
        return ResponseEntity.status(status).body(Map.of("received", status == 200, "signatureValid", valid));
    }

    @GetMapping("/received")
    public List<ReceivedEvent> list() {
        return new ArrayList<>(received);
    }

    private boolean verify(String endpointId, String signature, String body) {
        if (endpointId == null) {
            return false;
        }
        try {
            return endpoints.findById(UUID.fromString(endpointId))
                    .map(e -> WebhookSigner.verify(e.getSecret(), signature, body, Instant.now(), TOLERANCE))
                    .orElse(false);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
