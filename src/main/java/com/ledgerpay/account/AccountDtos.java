package com.ledgerpay.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/**
 * Request/response shapes for the account API. Kept separate from the
 * {@link Account} entity so the database model can change without breaking clients.
 */
public final class AccountDtos {

    private AccountDtos() {
    }

    public record CreateAccountRequest(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Pattern(regexp = "[A-Z]{3}", message = "must be a 3-letter ISO currency code") String currency) {
    }

    /** balance is in minor units, e.g. 150050 = INR 1500.50. */
    public record AccountResponse(UUID id, String name, AccountType type, String systemCode,
                                  String currency, long balance, Instant createdAt) {

        public static AccountResponse from(Account a) {
            return new AccountResponse(a.getId(), a.getName(), a.getType(), a.getSystemCode(),
                    a.getCurrency(), a.getBalance(), a.getCreatedAt());
        }
    }

    public record BalanceResponse(UUID accountId, String currency, long balance) {
    }
}
