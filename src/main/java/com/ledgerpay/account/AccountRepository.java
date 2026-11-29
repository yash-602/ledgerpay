package com.ledgerpay.account;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByTypeAndNameAndCurrency(AccountType type, String name, String currency);
}
