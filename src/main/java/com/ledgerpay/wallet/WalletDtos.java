package com.ledgerpay.wallet;

import com.ledgerpay.fraud.FraudAssessment;
import com.ledgerpay.fraud.FraudDecision;
import com.ledgerpay.ledger.LedgerDtos.TransactionResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public final class WalletDtos {

    /** Upper bound on any single amount: 1 trillion minor units. Keeps arithmetic far from overflow. */
    public static final long MAX_AMOUNT = 1_000_000_000_000L;

    private WalletDtos() {
    }

    public record DepositRequest(
            @NotNull UUID accountId,
            @NotNull @Positive @Max(MAX_AMOUNT) Long amount,
            @NotBlank @Size(max = 100) String bankReference) {
    }

    public record WithdrawalRequest(
            @NotNull UUID accountId,
            @NotNull @Positive @Max(MAX_AMOUNT) Long amount) {
    }

    public record TransferRequest(
            @NotNull UUID fromAccountId,
            @NotNull UUID toAccountId,
            @NotNull @Positive @Max(MAX_AMOUNT) Long amount,
            @Size(max = 140) String note) {
    }

    public record RiskResponse(FraudDecision decision, int score, List<String> reasons) {

        public static RiskResponse from(FraudAssessment a) {
            return new RiskResponse(a.decision(), a.score(), a.reasons());
        }
    }

    public record WalletOperationResponse(TransactionResponse transaction, RiskResponse risk) {
    }
}
