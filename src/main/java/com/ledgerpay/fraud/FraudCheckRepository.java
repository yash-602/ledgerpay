package com.ledgerpay.fraud;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface FraudCheckRepository extends JpaRepository<FraudCheck, UUID> {

    long countByAccountIdAndCreatedAtAfter(UUID accountId, Instant since);

    long countByDecision(FraudDecision decision);

    List<FraudCheck> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
