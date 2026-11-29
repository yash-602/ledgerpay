package com.ledgerpay.ledger;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface JournalTransactionRepository extends JpaRepository<JournalTransaction, UUID> {

    List<JournalTransaction> findAllByOrderByCreatedAtDesc(Pageable pageable);

    List<JournalTransaction> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);

    List<JournalTransaction> findByTypeInOrderByCreatedAtAsc(Collection<TransactionType> types);

    boolean existsByExternalReference(String externalReference);
}
