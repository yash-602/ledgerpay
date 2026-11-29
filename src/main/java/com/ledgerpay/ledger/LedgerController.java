package com.ledgerpay.ledger;

import com.ledgerpay.ledger.LedgerDtos.LedgerTotalResponse;
import com.ledgerpay.ledger.LedgerDtos.PostTransactionRequest;
import com.ledgerpay.ledger.LedgerDtos.TransactionResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/ledger")
public class LedgerController {

    private final LedgerService ledger;

    public LedgerController(LedgerService ledger) {
        this.ledger = ledger;
    }

    @PostMapping("/transactions")
    @ResponseStatus(HttpStatus.CREATED)
    public TransactionResponse post(@Valid @RequestBody PostTransactionRequest request) {
        return TransactionResponse.from(ledger.post(request.description(), request.toLines()));
    }

    /** Health check for the ledger invariant: total must always be 0. */
    @GetMapping("/total")
    public LedgerTotalResponse total() {
        long total = ledger.ledgerTotal();
        return new LedgerTotalResponse(total, total == 0);
    }
}
