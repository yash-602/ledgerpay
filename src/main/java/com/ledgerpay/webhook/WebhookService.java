package com.ledgerpay.webhook;

import com.ledgerpay.account.AccountService;
import com.ledgerpay.common.ConflictException;
import com.ledgerpay.common.NotFoundException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Service
public class WebhookService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final WebhookEndpointRepository endpoints;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookUrlValidator urlValidator;
    private final AccountService accounts;

    public WebhookService(WebhookEndpointRepository endpoints, WebhookDeliveryRepository deliveries,
                          WebhookUrlValidator urlValidator, AccountService accounts) {
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.urlValidator = urlValidator;
        this.accounts = accounts;
    }

    @Transactional
    public WebhookEndpoint register(UUID accountId, String url) {
        accounts.getUserAccount(accountId);
        urlValidator.validate(url);
        return endpoints.save(new WebhookEndpoint(accountId, url.trim(), newSecret()));
    }

    @Transactional
    public WebhookEndpoint deactivate(UUID endpointId) {
        WebhookEndpoint endpoint = endpoints.findById(endpointId)
                .orElseThrow(() -> new NotFoundException("Webhook endpoint not found: " + endpointId));
        endpoint.deactivate();
        return endpoint;
    }

    @Transactional(readOnly = true)
    public List<WebhookEndpoint> listEndpoints() {
        return endpoints.findAllByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public List<WebhookDelivery> recentDeliveries(int limit) {
        return deliveries.findAllByOrderByCreatedAtDesc(PageRequest.of(0, limit));
    }

    @Transactional(readOnly = true)
    public List<WebhookDelivery> deliveriesForAccount(UUID accountId) {
        return deliveries.findForAccount(accountId);
    }

    /** Manually re-queue a dead-lettered delivery, e.g. after the merchant fixed their server. */
    @Transactional
    public WebhookDelivery retry(UUID deliveryId) {
        WebhookDelivery delivery = deliveries.findById(deliveryId)
                .orElseThrow(() -> new NotFoundException("Webhook delivery not found: " + deliveryId));
        if (delivery.getStatus() != DeliveryStatus.FAILED) {
            throw new ConflictException("Only FAILED deliveries can be retried");
        }
        delivery.requeue();
        return delivery;
    }

    /** 32 random bytes from a cryptographically secure generator. */
    private static String newSecret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return "whsec_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
