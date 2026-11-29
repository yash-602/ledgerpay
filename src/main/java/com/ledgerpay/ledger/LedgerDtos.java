package com.ledgerpay.ledger;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class LedgerDtos {

    private LedgerDtos() {
    }

    public record PostTransactionRequest(
            @NotBlank @Size(max = 255) String description,
            @NotNull @Size(min = 2, message = "must contain at least two entries") List<@Valid EntryRequest> entries) {

        public List<EntryLine> toLines() {
            return entries.stream().map(e -> new EntryLine(e.accountId(), e.amount())).toList();
        }
    }

    /** amount in minor units: negative = debit, positive = credit. */
    public record EntryRequest(@NotNull UUID accountId, @NotNull Long amount) {
    }

    public record EntryResponse(UUID id, UUID accountId, long amount) {

        public static EntryResponse from(LedgerEntry e) {
            return new EntryResponse(e.getId(), e.getAccount().getId(), e.getAmount());
        }
    }

    public record TransactionResponse(UUID id, TransactionType type, String description, String externalReference,
                                      UUID paymentId, long amount, Instant createdAt, List<EntryResponse> entries) {

        public static TransactionResponse from(JournalTransaction t) {
            return new TransactionResponse(t.getId(), t.getType(), t.getDescription(), t.getExternalReference(),
                    t.getPaymentId(), t.getAmount(), t.getCreatedAt(),
                    t.getEntries().stream().map(EntryResponse::from).toList());
        }
    }

    /** One row of an account statement. */
    public record StatementLine(UUID entryId, UUID transactionId, TransactionType type, String description,
                                long amount, Instant createdAt) {

        public static StatementLine from(LedgerEntry e) {
            JournalTransaction t = e.getTransaction();
            return new StatementLine(e.getId(), t.getId(), t.getType(), t.getDescription(), e.getAmount(), e.getCreatedAt());
        }
    }

    public record LedgerTotalResponse(long total, boolean balanced) {
    }
}
