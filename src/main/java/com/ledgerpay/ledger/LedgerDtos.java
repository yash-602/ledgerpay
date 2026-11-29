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

        List<EntryLine> toLines() {
            return entries.stream().map(e -> new EntryLine(e.accountId(), e.amount())).toList();
        }
    }

    /** amount in minor units: negative = debit, positive = credit. */
    public record EntryRequest(@NotNull UUID accountId, @NotNull Long amount) {
    }

    public record EntryResponse(UUID id, UUID accountId, long amount) {

        static EntryResponse from(LedgerEntry e) {
            return new EntryResponse(e.getId(), e.getAccount().getId(), e.getAmount());
        }
    }

    public record TransactionResponse(UUID id, String description, Instant createdAt, List<EntryResponse> entries) {

        static TransactionResponse from(JournalTransaction t) {
            return new TransactionResponse(t.getId(), t.getDescription(), t.getCreatedAt(),
                    t.getEntries().stream().map(EntryResponse::from).toList());
        }
    }

    public record LedgerTotalResponse(long total, boolean balanced) {
    }
}
