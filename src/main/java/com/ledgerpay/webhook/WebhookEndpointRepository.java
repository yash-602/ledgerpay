package com.ledgerpay.webhook;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WebhookEndpointRepository extends JpaRepository<WebhookEndpoint, UUID> {

    List<WebhookEndpoint> findByAccountIdAndActiveTrue(UUID accountId);

    List<WebhookEndpoint> findAllByOrderByCreatedAtDesc();
}
