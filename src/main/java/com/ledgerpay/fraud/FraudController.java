package com.ledgerpay.fraud;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/fraud")
public class FraudController {

    private final FraudService fraud;

    public FraudController(FraudService fraud) {
        this.fraud = fraud;
    }

    public record FraudCheckResponse(UUID id, UUID accountId, FraudOperation operation, long amount,
                                     FraudDecision decision, int score, String reasons, Instant createdAt) {

        static FraudCheckResponse from(FraudCheck c) {
            return new FraudCheckResponse(c.getId(), c.getAccountId(), c.getOperation(), c.getAmount(),
                    c.getDecision(), c.getScore(), c.getReasons(), c.getCreatedAt());
        }
    }

    @GetMapping("/checks")
    public List<FraudCheckResponse> recent(@RequestParam(defaultValue = "50") int limit) {
        return fraud.recent(Math.max(1, Math.min(limit, 200))).stream().map(FraudCheckResponse::from).toList();
    }
}
