package com.ledgerpay.account;

import com.ledgerpay.account.AccountDtos.AccountResponse;
import com.ledgerpay.account.AccountDtos.BalanceResponse;
import com.ledgerpay.account.AccountDtos.CreateAccountRequest;
import com.ledgerpay.common.PageResponse;
import com.ledgerpay.ledger.LedgerDtos.StatementLine;
import com.ledgerpay.ledger.LedgerService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accounts;
    private final LedgerService ledger;

    public AccountController(AccountService accounts, LedgerService ledger) {
        this.accounts = accounts;
        this.ledger = ledger;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse create(@Valid @RequestBody CreateAccountRequest request) {
        return AccountResponse.from(accounts.createUserAccount(request.name(), request.currency()));
    }

    @GetMapping
    public List<AccountResponse> list() {
        return accounts.list().stream().map(AccountResponse::from).toList();
    }

    @GetMapping("/{id}")
    public AccountResponse get(@PathVariable UUID id) {
        return AccountResponse.from(accounts.get(id));
    }

    @GetMapping("/{id}/balance")
    public BalanceResponse balance(@PathVariable UUID id) {
        Account account = accounts.get(id);
        return new BalanceResponse(id, account.getCurrency(), account.getBalance());
    }

    @GetMapping("/{id}/entries")
    public PageResponse<StatementLine> statement(@PathVariable UUID id,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.max(1, Math.min(size, 100)));
        return PageResponse.from(ledger.statement(id, pageable), StatementLine::from);
    }
}
