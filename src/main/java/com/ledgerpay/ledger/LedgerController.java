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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/ledger")
public class LedgerController {

    private final LedgerService ledger;

    public LedgerController(LedgerService ledger) {
        this.ledger = ledger;
    }

    /** Manual journal entry (ADJUSTMENT). Goes through exactly the same rules as every other posting. */
    @PostMapping("/transactions")
    @ResponseStatus(HttpStatus.CREATED)
    public TransactionResponse post(@Valid @RequestBody PostTransactionRequest request) {
        return TransactionResponse.from(ledger.post(request.description(), request.toLines()));
    }

    @GetMapping("/transactions")
    public List<TransactionResponse> recent(@RequestParam(defaultValue = "25") int limit) {
        int capped = Math.max(1, Math.min(limit, 100));
        return ledger.recent(capped).stream().map(TransactionResponse::from).toList();
    }

    /** Health check for the ledger invariant: total must always be 0. */
    @GetMapping("/total")
    public LedgerTotalResponse total() {
        long total = ledger.ledgerTotal();
        return new LedgerTotalResponse(total, total == 0);
    }
}
