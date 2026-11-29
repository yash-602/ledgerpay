package com.ledgerpay.account;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findBySystemCodeAndCurrency(String systemCode, String currency);

    List<Account> findAllByOrderByTypeDescCreatedAtAsc();

    long countByType(AccountType type);

    long countByTypeAndBalanceLessThan(AccountType type, long balance);
}
