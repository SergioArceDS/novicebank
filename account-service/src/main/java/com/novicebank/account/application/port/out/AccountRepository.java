package com.novicebank.account.application.port.out;

import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.OwnerId;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface AccountRepository {

    void lockOwner(OwnerId owner);

    long countByOwner(OwnerId owner);

    boolean existsByNumber(AccountNumber number);

    void add(Account account);

    void update(Account account);

    Optional<Account> findByIdAndOwnerForUpdate(AccountId id, OwnerId owner);

    Optional<Account> findByIdAndOwner(AccountId id, OwnerId owner);

    Optional<Account> findByNumber(AccountNumber number);

    Optional<AccountId> findIdByNumber(AccountNumber number);

    List<Account> lockInIdOrder(Set<AccountId> ids);

    List<Account> findByOwner(OwnerId owner);
}
