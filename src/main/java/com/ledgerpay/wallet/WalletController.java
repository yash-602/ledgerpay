package com.ledgerpay.wallet;

import com.fasterxml.jackson.databind.JsonNode;
import com.ledgerpay.common.GlobalExceptionHandler;
import com.ledgerpay.idempotency.IdempotencyService;
import com.ledgerpay.ledger.LedgerDtos.TransactionResponse;
import com.ledgerpay.wallet.WalletDtos.DepositRequest;
import com.ledgerpay.wallet.WalletDtos.RiskResponse;
import com.ledgerpay.wallet.WalletDtos.TransferRequest;
import com.ledgerpay.wallet.WalletDtos.WalletOperationResponse;
import com.ledgerpay.wallet.WalletDtos.WithdrawalRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Every endpoint here moves money, so every endpoint requires an Idempotency-Key:
 * a client that times out can safely send the exact same request again.
 */
@RestController
@RequestMapping("/api/wallet")
public class WalletController {

    private final WalletService wallet;
    private final IdempotencyService idempotency;

    public WalletController(WalletService wallet, IdempotencyService idempotency) {
        this.wallet = wallet;
        this.idempotency = idempotency;
    }

    @PostMapping("/deposits")
    public ResponseEntity<JsonNode> deposit(@RequestHeader(IdempotencyService.HEADER) String key,
                                            @Valid @RequestBody DepositRequest request) {
        return idempotency.execute("wallet.deposit", key, request, () -> {
            var txn = wallet.deposit(request.accountId(), request.amount(), request.bankReference().trim());
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(new WalletOperationResponse(TransactionResponse.from(txn), null));
        });
    }

    @PostMapping("/withdrawals")
    public ResponseEntity<JsonNode> withdraw(@RequestHeader(IdempotencyService.HEADER) String key,
                                             @Valid @RequestBody WithdrawalRequest request) {
        return idempotency.execute("wallet.withdrawal", key, request,
                () -> toResponse(wallet.withdraw(request.accountId(), request.amount())));
    }

    @PostMapping("/transfers")
    public ResponseEntity<JsonNode> transfer(@RequestHeader(IdempotencyService.HEADER) String key,
                                             @Valid @RequestBody TransferRequest request) {
        return idempotency.execute("wallet.transfer", key, request,
                () -> toResponse(wallet.transfer(request.fromAccountId(), request.toAccountId(),
                        request.amount(), request.note())));
    }

    private static ResponseEntity<?> toResponse(WalletResult result) {
        RiskResponse risk = RiskResponse.from(result.fraud());
        if (result.declined()) {
            ProblemDetail pd = GlobalExceptionHandler.problem(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Declined by risk checks", String.join("; ", result.fraud().reasons()));
            pd.setProperty("risk", risk);
            return ResponseEntity.unprocessableEntity().body(pd);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new WalletOperationResponse(TransactionResponse.from(result.transaction()), risk));
    }
}
