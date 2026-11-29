package com.ledgerpay.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Sends pending outbox rows to merchants, with retries.
 *
 * Important detail: the HTTP call happens OUTSIDE any database transaction.
 * Holding a transaction (and its connection and locks) open while waiting up to
 * 5 seconds on someone else's server would exhaust the connection pool.
 *
 * Retry schedule: exponential backoff with jitter, e.g. 5s, 10s, 20s, 40s ...
 * capped at maxBackoff. After maxAttempts the delivery is marked FAILED.
 */
@Component
public class WebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);

    public static final String EVENT_HEADER = "LedgerPay-Event";
    public static final String DELIVERY_HEADER = "LedgerPay-Delivery";
    public static final String ENDPOINT_HEADER = "LedgerPay-Endpoint";

    private final WebhookDeliveryRepository deliveries;
    private final WebhookEndpointRepository endpoints;
    private final WebhookUrlValidator urlValidator;
    private final WebhookProperties props;
    private final TransactionTemplate tx;
    private final RestClient http;

    public WebhookDispatcher(WebhookDeliveryRepository deliveries, WebhookEndpointRepository endpoints,
                             WebhookUrlValidator urlValidator, WebhookProperties props,
                             PlatformTransactionManager transactionManager, RestClient.Builder restClientBuilder) {
        this.deliveries = deliveries;
        this.endpoints = endpoints;
        this.urlValidator = urlValidator;
        this.props = props;
        this.tx = new TransactionTemplate(transactionManager);

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(props.requestTimeout());
        requestFactory.setReadTimeout(props.requestTimeout());
        this.http = restClientBuilder.requestFactory(requestFactory).build();
    }

    /** Delivers every due row once. Returns how many were attempted. */
    public int dispatchDue() {
        List<UUID> due = tx.execute(s -> deliveries.findDueIds(DeliveryStatus.PENDING, Instant.now(),
                PageRequest.of(0, props.batchSize())));
        if (due == null) {
            return 0;
        }
        due.forEach(this::deliver);
        return due.size();
    }

    void deliver(UUID deliveryId) {
        Attempt attempt = tx.execute(s -> prepare(deliveryId));
        if (attempt == null) {
            return;
        }

        Outcome outcome = send(attempt);

        tx.executeWithoutResult(s -> deliveries.findById(deliveryId).ifPresent(d -> {
            Instant now = Instant.now();
            if (outcome.success()) {
                d.recordSuccess(now, outcome.status());
            } else {
                d.recordFailure(now, outcome.status(), outcome.error(), props.maxAttempts(), backoff(d.getAttempts() + 1));
                if (d.getStatus() == DeliveryStatus.FAILED) {
                    log.warn("Webhook delivery {} failed permanently after {} attempts", d.getId(), d.getAttempts());
                }
            }
        }));
    }

    private Attempt prepare(UUID deliveryId) {
        WebhookDelivery d = deliveries.findById(deliveryId).orElse(null);
        if (d == null || d.getStatus() != DeliveryStatus.PENDING) {
            return null;
        }
        WebhookEndpoint endpoint = endpoints.findById(d.getEndpointId()).orElse(null);
        if (endpoint == null || !endpoint.isActive()) {
            d.recordFailure(Instant.now(), null, "Endpoint inactive", 1, Duration.ZERO);
            return null;
        }
        return new Attempt(d.getId(), d.getEventType(), d.getPayload(), endpoint.getId(), endpoint.getUrl(), endpoint.getSecret());
    }

    private Outcome send(Attempt a) {
        try {
            var uri = urlValidator.validate(a.url());
            String signature = WebhookSigner.signatureHeader(a.secret(), Instant.now().getEpochSecond(), a.payload());
            int status = http.post()
                    .uri(uri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(WebhookSigner.SIGNATURE_HEADER, signature)
                    .header(EVENT_HEADER, a.eventType())
                    .header(DELIVERY_HEADER, a.deliveryId().toString())
                    .header(ENDPOINT_HEADER, a.endpointId().toString())
                    .body(a.payload())
                    .exchange((request, response) -> response.getStatusCode().value());
            boolean ok = status >= 200 && status < 300;
            return new Outcome(ok, status, ok ? null : "Endpoint responded with HTTP " + status);
        } catch (Exception e) {
            return new Outcome(false, null, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** base * 2^(attempt-1), capped, then +/-20% jitter so retries from many deliveries don't line up. */
    Duration backoff(int attempt) {
        long baseMs = props.baseBackoff().toMillis();
        long exp = baseMs * (1L << Math.min(attempt - 1, 20));
        long capped = Math.min(exp, props.maxBackoff().toMillis());
        double jitter = 0.8 + ThreadLocalRandom.current().nextDouble() * 0.4;
        return Duration.ofMillis((long) (capped * jitter));
    }

    private record Attempt(UUID deliveryId, String eventType, String payload, UUID endpointId, String url, String secret) {
    }

    private record Outcome(boolean success, Integer status, String error) {
    }
}
