package com.ledgerpay.payment;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    List<Payment> findAllByOrderByCreatedAtDesc(Pageable pageable);

    long countByStatus(PaymentStatus status);

    /** Money that should currently be sitting in PAYMENT_HOLDS for this currency. */
    @Query("select coalesce(sum(p.amount), 0) from Payment p where p.status = :status and p.currency = :currency")
    long sumAmountByStatusAndCurrency(@Param("status") PaymentStatus status, @Param("currency") String currency);
}
