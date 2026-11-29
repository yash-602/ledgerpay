package com.ledgerpay.sandbox;

import com.ledgerpay.account.AccountDtos.AccountResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/sandbox")
public class SandboxController {

    private final SandboxService sandbox;

    public SandboxController(SandboxService sandbox) {
        this.sandbox = sandbox;
    }

    public record SandboxAccountResponse(AccountResponse account, UUID webhookEndpointId) {

        static SandboxAccountResponse from(SandboxService.SandboxAccount a) {
            return new SandboxAccountResponse(AccountResponse.from(a.account()), a.webhookEndpointId());
        }
    }

    public record SandboxResponse(Map<String, SandboxAccountResponse> accounts, Map<String, UUID> systemAccounts) {
    }

    /** deposit is in minor units, capped at INR 1,00,000. */
    public record CreateSandboxAccountRequest(
            @NotBlank @Size(max = 60) String name,
            @NotNull @PositiveOrZero @Max(10_000_000) Long deposit,
            @Min(0) @Max(5) Integer webhookFailTimes) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SandboxResponse create() {
        Map<String, SandboxAccountResponse> accounts = new LinkedHashMap<>();
        sandbox.create().forEach((role, a) -> accounts.put(role, SandboxAccountResponse.from(a)));
        return new SandboxResponse(accounts, sandbox.systemAccountIds());
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public SandboxAccountResponse createAccount(@Valid @RequestBody CreateSandboxAccountRequest request) {
        return SandboxAccountResponse.from(
                sandbox.account(request.name().trim(), request.deposit(), request.webhookFailTimes()));
    }
}
