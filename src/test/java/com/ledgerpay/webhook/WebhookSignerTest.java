package com.ledgerpay.webhook;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookSignerTest {

    private static final String SECRET = "whsec_test_secret";
    private static final String BODY = "{\"type\":\"payment.captured\"}";
    private static final Duration TOLERANCE = Duration.ofMinutes(5);

    @Test
    void validSignatureVerifies() {
        Instant now = Instant.ofEpochSecond(1_800_000_000L);
        String header = WebhookSigner.signatureHeader(SECRET, now.getEpochSecond(), BODY);
        assertThat(WebhookSigner.verify(SECRET, header, BODY, now, TOLERANCE)).isTrue();
    }

    @Test
    void tamperedBodyFails() {
        Instant now = Instant.ofEpochSecond(1_800_000_000L);
        String header = WebhookSigner.signatureHeader(SECRET, now.getEpochSecond(), BODY);
        assertThat(WebhookSigner.verify(SECRET, header, BODY.replace("captured", "refunded"), now, TOLERANCE)).isFalse();
    }

    @Test
    void wrongSecretFails() {
        Instant now = Instant.ofEpochSecond(1_800_000_000L);
        String header = WebhookSigner.signatureHeader(SECRET, now.getEpochSecond(), BODY);
        assertThat(WebhookSigner.verify("whsec_other", header, BODY, now, TOLERANCE)).isFalse();
    }

    @Test
    void replayedOldSignatureFails() {
        Instant signedAt = Instant.ofEpochSecond(1_800_000_000L);
        String header = WebhookSigner.signatureHeader(SECRET, signedAt.getEpochSecond(), BODY);
        assertThat(WebhookSigner.verify(SECRET, header, BODY, signedAt.plus(Duration.ofMinutes(6)), TOLERANCE)).isFalse();
    }

    @Test
    void malformedHeaderFails() {
        Instant now = Instant.now();
        assertThat(WebhookSigner.verify(SECRET, null, BODY, now, TOLERANCE)).isFalse();
        assertThat(WebhookSigner.verify(SECRET, "garbage", BODY, now, TOLERANCE)).isFalse();
        assertThat(WebhookSigner.verify(SECRET, "t=abc,v1=00", BODY, now, TOLERANCE)).isFalse();
    }

    @Test
    void knownTestVector() {
        // HMAC-SHA256("key", "The quick brown fox jumps over the lazy dog")
        assertThat(WebhookSigner.hmacHex("key", "The quick brown fox jumps over the lazy dog"))
                .isEqualTo("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8");
    }
}
