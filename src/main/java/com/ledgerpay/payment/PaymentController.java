package com.ledgerpay.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.ledgerpay.idempotency.IdempotencyService;
import com.ledgerpay.ledger.LedgerDtos.TransactionResponse;
import com.ledgerpay.ledger.LedgerService;
import com.ledgerpay.payment.PaymentDtos.AuthorizeRequest;
import com.ledgerpay.payment.PaymentDtos.CreatePaymentRequest;
import com.ledgerpay.payment.PaymentDtos.PaymentDetailResponse;
import com.ledgerpay.payment.PaymentDtos.PaymentResponse;
import com.ledgerpay.payment.PaymentDtos.RefundRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Creating a payment and refunding one create new money movements, so they need an
 * Idempotency-Key. authorize/capture/cancel are state transitions: repeating them is
 * already safe because the state machine rejects a second capture with 409.
 */
@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService payments;
    private final LedgerService ledger;
    private final IdempotencyService idempotency;

    public PaymentController(PaymentService payments, LedgerService ledger, IdempotencyService idempotency) {
        this.payments = payments;
        this.ledger = ledger;
        this.idempotency = idempotency;
    }

    @PostMapping
    public ResponseEntity<JsonNode> create(@RequestHeader(IdempotencyService.HEADER) String key,
                                           @Valid @RequestBody CreatePaymentRequest request) {
        return idempotency.execute("payments.create", key, request, () ->
                ResponseEntity.status(HttpStatus.CREATED).body(PaymentResponse.from(
                        payments.create(request.merchantAccountId(), request.amount(), request.description()))));
    }

    @GetMapping
    public List<PaymentResponse> recent(@RequestParam(defaultValue = "25") int limit) {
        return payments.recent(Math.max(1, Math.min(limit, 100))).stream().map(PaymentResponse::from).toList();
    }

    @GetMapping("/{id}")
    public PaymentDetailResponse get(@PathVariable UUID id) {
        PaymentResponse payment = PaymentResponse.from(payments.get(id));
        List<TransactionResponse> txns = ledger.forPayment(id).stream().map(TransactionResponse::from).toList();
        return new PaymentDetailResponse(payment, txns);
    }

    @PostMapping("/{id}/authorize")
    public PaymentResponse authorize(@PathVariable UUID id, @Valid @RequestBody AuthorizeRequest request) {
        return PaymentResponse.from(payments.authorize(id, request.customerAccountId()));
    }

    @PostMapping("/{id}/capture")
    public PaymentResponse capture(@PathVariable UUID id) {
        return PaymentResponse.from(payments.capture(id));
    }

    @PostMapping("/{id}/cancel")
    public PaymentResponse cancel(@PathVariable UUID id) {
        return PaymentResponse.from(payments.cancel(id));
    }

    @PostMapping("/{id}/refunds")
    public ResponseEntity<JsonNode> refund(@PathVariable UUID id,
                                           @RequestHeader(IdempotencyService.HEADER) String key,
                                           @Valid @RequestBody RefundRequest request) {
        return idempotency.execute("payments.refund:" + id, key, request, () ->
                ResponseEntity.ok(PaymentResponse.from(payments.refund(id, request.amount()))));
    }
}
