package com.ledgerpay.payment;

import com.ledgerpay.ledger.LedgerDtos.TransactionResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.ledgerpay.wallet.WalletDtos.MAX_AMOUNT;

public final class PaymentDtos {

    private PaymentDtos() {
    }

    public record CreatePaymentRequest(
            @NotNull UUID merchantAccountId,
            @NotNull @Positive @Max(MAX_AMOUNT) Long amount,
            @NotBlank @Size(max = 255) String description) {
    }

    public record AuthorizeRequest(@NotNull UUID customerAccountId) {
    }

    public record RefundRequest(@NotNull @Positive @Max(MAX_AMOUNT) Long amount) {
    }

    public record PaymentResponse(UUID id, UUID merchantAccountId, UUID customerAccountId, long amount,
                                  String currency, PaymentStatus status, long feeAmount, long feeRefunded,
                                  long refundedAmount, long refundableAmount, String description, String failureReason,
                                  Instant createdAt, Instant updatedAt) {

        public static PaymentResponse from(Payment p) {
            return new PaymentResponse(p.getId(), p.getMerchantAccountId(), p.getCustomerAccountId(), p.getAmount(),
                    p.getCurrency(), p.getStatus(), p.getFeeAmount(), p.getFeeRefunded(), p.getRefundedAmount(),
                    p.getStatus() == PaymentStatus.CAPTURED || p.getStatus() == PaymentStatus.PARTIALLY_REFUNDED
                            ? p.refundableAmount() : 0,
                    p.getDescription(), p.getFailureReason(), p.getCreatedAt(), p.getUpdatedAt());
        }
    }

    /** A payment together with every ledger transaction it produced, in order. */
    public record PaymentDetailResponse(PaymentResponse payment, List<TransactionResponse> ledgerTransactions) {
    }
}
