package com.ledgerpay.fraud;

import com.ledgerpay.common.Money;
import com.ledgerpay.ledger.LedgerEntryRepository;
import org.springframework.beans.factory.annotation.Value;
import com.ledgerpay.trace.Trace;
import com.ledgerpay.trace.Trace.Stage;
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
    private final String currency;

    public FraudService(FraudProperties props, FraudCheckRepository checks, LedgerEntryRepository entries,
                        @Value("${ledgerpay.default-currency}") String currency) {
        this.rules = new FraudRules(props, currency);
        this.props = props;
        this.checks = checks;
        this.entries = entries;
        this.currency = currency;
    }

    @Transactional
    public FraudAssessment assess(UUID accountId, FraudOperation operation, long amount) {
        Instant since = Instant.now().minus(props.velocityWindow());
        long recentAttempts = checks.countByAccountIdAndCreatedAtAfter(accountId, since);
        List<Long> recentAmounts = entries.findRecentDebitAmounts(accountId, PageRequest.of(0, HISTORY_SIZE));

        FraudAssessment assessment = rules.evaluate(amount, recentAttempts, recentAmounts);
        checks.save(new FraudCheck(accountId, operation, amount, assessment));

        if (Trace.active()) {
            double average = recentAmounts.stream().mapToLong(Long::longValue).average().orElse(0);
            String facts = "Velocity: " + recentAttempts + " earlier attempts in the last " + props.velocityWindow().toSeconds()
                    + "s (limit " + props.velocityMaxCount() + "). Single-payment limit: " + Money.format(props.maxAmount(), currency)
                    + ". History: " + recentAmounts.size() + " recent debits"
                    + (recentAmounts.isEmpty() ? "" : ", average " + Money.format(Math.round(average), currency)) + ".";
            String outcome = assessment.reasons().isEmpty() ? " No rule fired." : " Fired: " + String.join("; ", assessment.reasons());
            Trace.step(Stage.FRAUD, "Risk check: " + assessment.decision() + " (score " + assessment.score() + ")",
                    facts + outcome,
                    Trace.data("decision", assessment.decision(), "score", assessment.score(), "reasons", assessment.reasons(),
                            "recentAttempts", recentAttempts, "velocityLimit", props.velocityMaxCount()));
        }
        return assessment;
    }

    @Transactional(readOnly = true)
    public List<FraudCheck> recent(int limit) {
        return checks.findAllByOrderByCreatedAtDesc(PageRequest.of(0, limit));
    }
}
