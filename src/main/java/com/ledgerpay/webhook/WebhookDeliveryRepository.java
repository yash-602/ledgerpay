package com.ledgerpay.webhook;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {

    @Query("select d.id from WebhookDelivery d where d.status = :status and d.nextAttemptAt <= :now order by d.nextAttemptAt")
    List<UUID> findDueIds(@Param("status") DeliveryStatus status, @Param("now") Instant now, Pageable pageable);

    List<WebhookDelivery> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Query("""
            select d from WebhookDelivery d
            where d.endpointId in (select e.id from WebhookEndpoint e where e.accountId = :accountId)
            order by d.createdAt asc
            """)
    List<WebhookDelivery> findForAccount(@Param("accountId") UUID accountId);

    long countByStatus(DeliveryStatus status);
}
