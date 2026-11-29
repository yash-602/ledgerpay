package com.ledgerpay.webhook;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("ledgerpay.webhooks")
public record WebhookProperties(
        boolean dispatcherEnabled,
        Duration pollInterval,
        int batchSize,
        int maxAttempts,
        Duration baseBackoff,
        Duration maxBackoff,
        Duration requestTimeout,
        boolean allowPrivateHosts) {
}
