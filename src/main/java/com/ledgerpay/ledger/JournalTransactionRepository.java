package com.ledgerpay.ledger;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JournalTransactionRepository extends JpaRepository<JournalTransaction, UUID> {
}
