package com.ledgerpay.webhook;

import com.ledgerpay.common.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookUrlValidatorTest {

    private final WebhookUrlValidator strict = new WebhookUrlValidator(props(false));

    @Test
    void rejectsInternalAddressesInProduction() {
        for (String url : new String[]{
                "http://localhost:8080/hook",
                "http://127.0.0.1/hook",
                "http://10.0.0.5/hook",
                "http://192.168.1.10/hook",
                "http://169.254.169.254/latest/meta-data",
                "http://[::1]/hook"}) {
            assertThatThrownBy(() -> strict.validate(url)).as(url).isInstanceOf(BusinessRuleException.class);
        }
    }

    @Test
    void rejectsNonHttpSchemesAndCredentials() {
        assertThatThrownBy(() -> strict.validate("ftp://example.com/x")).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> strict.validate("file:///etc/passwd")).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> strict.validate("http://user:pass@8.8.8.8/x")).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void acceptsPublicAddress() {
        assertThatCode(() -> strict.validate("https://8.8.8.8/webhooks")).doesNotThrowAnyException();
    }

    @Test
    void localDevelopmentMayUseLocalhost() {
        WebhookUrlValidator lenient = new WebhookUrlValidator(props(true));
        assertThatCode(() -> lenient.validate("http://localhost:8080/demo/webhooks/receive")).doesNotThrowAnyException();
    }

    private static WebhookProperties props(boolean allowPrivate) {
        return new WebhookProperties(false, Duration.ofSeconds(2), 20, 8,
                Duration.ofSeconds(5), Duration.ofMinutes(10), Duration.ofSeconds(5), allowPrivate);
    }
}
