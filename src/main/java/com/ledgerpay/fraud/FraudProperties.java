package com.ledgerpay.fraud;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Thresholds for the risk rules, bound from ledgerpay.fraud.* in application.yml.
 * All amounts are in minor units.
 */
@ConfigurationProperties("ledgerpay.fraud")
public record FraudProperties(
        long maxAmount,
        int velocityMaxCount,
        Duration velocityWindow,
        int anomalyMultiplier,
        long anomalyMinAmount,
        int anomalyMinHistory) {
}
