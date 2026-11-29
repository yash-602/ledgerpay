package com.ledgerpay.webhook;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Polls the outbox. Disabled in tests, which call the dispatcher directly. */
@Component
@ConditionalOnProperty(name = "ledgerpay.webhooks.dispatcher-enabled", havingValue = "true")
public class WebhookDispatchScheduler {

    private final WebhookDispatcher dispatcher;

    public WebhookDispatchScheduler(WebhookDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Scheduled(fixedDelayString = "${ledgerpay.webhooks.poll-interval}")
    public void poll() {
        dispatcher.dispatchDue();
    }
}
