package com.ledgerpay.fraud;

import com.ledgerpay.ledger.LedgerEntryRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Gathers the facts the rules need, runs them, and records the decision.
 * It runs inside the caller's transaction, before any money moves.
 */
@Service
public class FraudService {

    private static final int HISTORY_SIZE = 20;

    private final FraudRules rules;
    private final FraudProperties props;
    private final FraudCheckRepository checks;
    private final LedgerEntryRepository entries;

    public FraudService(FraudProperties props, FraudCheckRepository checks, LedgerEntryRepository entries) {
        this.rules = new FraudRules(props);
        this.props = props;
        this.checks = checks;
        this.entries = entries;
    }

    @Transactional
    public FraudAssessment assess(UUID accountId, FraudOperation operation, long amount) {
        Instant since = Instant.now().minus(props.velocityWindow());
        long recentAttempts = checks.countByAccountIdAndCreatedAtAfter(accountId, since);
        List<Long> recentAmounts = entries.findRecentDebitAmounts(accountId, PageRequest.of(0, HISTORY_SIZE));

        FraudAssessment assessment = rules.evaluate(amount, recentAttempts, recentAmounts);
        checks.save(new FraudCheck(accountId, operation, amount, assessment));
        return assessment;
    }

    @Transactional(readOnly = true)
    public List<FraudCheck> recent(int limit) {
        return checks.findAllByOrderByCreatedAtDesc(PageRequest.of(0, limit));
    }
}
