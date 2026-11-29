package com.ledgerpay.webhook;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/webhooks")
public class WebhookController {

    private final WebhookService webhooks;
    private final WebhookDispatcher dispatcher;

    public WebhookController(WebhookService webhooks, WebhookDispatcher dispatcher) {
        this.webhooks = webhooks;
        this.dispatcher = dispatcher;
    }

    public record RegisterEndpointRequest(@NotNull UUID accountId, @NotBlank @Size(max = 500) String url) {
    }

    /**
     * The secret is shown in full only in the response to registration,
     * the same way payment providers show a signing secret once.
     */
    public record EndpointResponse(UUID id, UUID accountId, String url, boolean active, String secret, Instant createdAt) {

        static EndpointResponse withSecret(WebhookEndpoint e) {
            return new EndpointResponse(e.getId(), e.getAccountId(), e.getUrl(), e.isActive(), e.getSecret(), e.getCreatedAt());
        }

        static EndpointResponse masked(WebhookEndpoint e) {
            String s = e.getSecret();
            return new EndpointResponse(e.getId(), e.getAccountId(), e.getUrl(), e.isActive(),
                    s.substring(0, 10) + "..." + s.substring(s.length() - 4), e.getCreatedAt());
        }
    }

    public record DeliveryResponse(UUID id, UUID endpointId, UUID eventId, String eventType, DeliveryStatus status,
                                   int attempts, Instant nextAttemptAt, Instant lastAttemptAt,
                                   Integer lastResponseStatus, String lastError, Instant deliveredAt,
                                   Instant createdAt, String payload) {

        static DeliveryResponse from(WebhookDelivery d) {
            return new DeliveryResponse(d.getId(), d.getEndpointId(), d.getEventId(), d.getEventType(), d.getStatus(),
                    d.getAttempts(), d.getNextAttemptAt(), d.getLastAttemptAt(), d.getLastResponseStatus(),
                    d.getLastError(), d.getDeliveredAt(), d.getCreatedAt(), d.getPayload());
        }
    }

    @PostMapping("/endpoints")
    @ResponseStatus(HttpStatus.CREATED)
    public EndpointResponse register(@Valid @RequestBody RegisterEndpointRequest request) {
        return EndpointResponse.withSecret(webhooks.register(request.accountId(), request.url()));
    }

    @GetMapping("/endpoints")
    public List<EndpointResponse> endpoints() {
        return webhooks.listEndpoints().stream().map(EndpointResponse::masked).toList();
    }

    @PostMapping("/endpoints/{id}/deactivate")
    public EndpointResponse deactivate(@PathVariable UUID id) {
        return EndpointResponse.masked(webhooks.deactivate(id));
    }

    @GetMapping("/deliveries")
    public List<DeliveryResponse> deliveries(@RequestParam(required = false) UUID accountId,
                                             @RequestParam(defaultValue = "50") int limit) {
        var list = accountId != null
                ? webhooks.deliveriesForAccount(accountId)
                : webhooks.recentDeliveries(Math.max(1, Math.min(limit, 200)));
        return list.stream().map(DeliveryResponse::from).toList();
    }

    @PostMapping("/deliveries/{id}/retry")
    public DeliveryResponse retry(@PathVariable UUID id) {
        return DeliveryResponse.from(webhooks.retry(id));
    }

    /** Runs one dispatcher pass immediately instead of waiting for the next poll. */
    @PostMapping("/dispatch")
    public DispatchResult dispatchNow() {
        return new DispatchResult(dispatcher.dispatchDue());
    }

    public record DispatchResult(int attempted) {
    }
}
