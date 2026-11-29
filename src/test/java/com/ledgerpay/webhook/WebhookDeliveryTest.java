package com.ledgerpay.webhook;

import com.ledgerpay.TestData;
import com.ledgerpay.account.Account;
import com.ledgerpay.demo.DemoWebhookReceiver;
import com.ledgerpay.payment.Payment;
import com.ledgerpay.payment.PaymentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real HTTP end to end: the app sends signed webhooks to its own demo receiver
 * over a real socket, and the receiver verifies the signature.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WebhookDeliveryTest {

    @LocalServerPort int port;

    @Autowired WebhookService webhooks;
    @Autowired WebhookDispatcher dispatcher;
    @Autowired WebhookDeliveryRepository deliveries;
    @Autowired DemoWebhookReceiver receiver;
    @Autowired PaymentService payments;
    @Autowired TestData data;

    @Test
    void paymentEventsAreDeliveredWithValidSignatures() {
        Account merchant = data.account("Merchant");
        Account customer = data.fundedAccount("Customer", 10_000);
        WebhookEndpoint endpoint = webhooks.register(merchant.getId(), receiverUrl(""));

        Payment p = payments.create(merchant.getId(), 1_000, "Webhook test");
        payments.authorize(p.getId(), customer.getId());

        dispatcher.dispatchDue();

        List<WebhookDelivery> mine = deliveriesFor(endpoint.getId());
        assertThat(mine).as(() -> describe(mine)).hasSize(2).allMatch(d -> d.getStatus() == DeliveryStatus.DELIVERED);
        assertThat(mine).extracting(WebhookDelivery::getEventType)
                .containsExactlyInAnyOrder("payment.created", "payment.authorized");
        assertThat(receiver.list()).anyMatch(e -> e.signatureValid() && "payment.authorized".equals(e.eventType()));
    }

    @Test
    void failedDeliveryIsRetriedLaterWithBackoff() {
        Account merchant = data.account("Flaky merchant");
        WebhookEndpoint endpoint = webhooks.register(merchant.getId(), receiverUrl("?failTimes=1"));
        payments.create(merchant.getId(), 1_000, "Retry test");

        dispatcher.dispatchDue();

        WebhookDelivery afterFirst = deliveriesFor(endpoint.getId()).get(0);
        assertThat(afterFirst.getStatus()).isEqualTo(DeliveryStatus.PENDING);
        assertThat(afterFirst.getAttempts()).isEqualTo(1);
        assertThat(afterFirst.getLastResponseStatus()).isEqualTo(500);
        assertThat(afterFirst.getNextAttemptAt()).isAfter(Instant.now());
    }

    @Test
    void backoffGrowsExponentiallyAndIsCapped() {
        // base 5s: attempt 1 ~5s, 2 ~10s, 3 ~20s (+/-20% jitter); capped at 10 minutes
        assertThat(dispatcher.backoff(1).toMillis()).isBetween(4_000L, 6_000L);
        assertThat(dispatcher.backoff(3).toMillis()).isBetween(16_000L, 24_000L);
        assertThat(dispatcher.backoff(30).toMillis()).isLessThanOrEqualTo(720_000L);
    }

    private static String describe(List<WebhookDelivery> list) {
        return list.stream().map(d -> d.getEventType() + "=" + d.getStatus() + " http=" + d.getLastResponseStatus()
                + " error=" + d.getLastError()).toList().toString();
    }

    private String receiverUrl(String query) {
        return "http://localhost:" + port + "/demo/webhooks/receive" + query;
    }

    private List<WebhookDelivery> deliveriesFor(UUID endpointId) {
        return deliveries.findAll().stream().filter(d -> d.getEndpointId().equals(endpointId)).toList();
    }
}
