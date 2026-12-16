package com.novicebank.account.domain.account;

import com.novicebank.account.domain.shared.DomainException;

public class AccountLimitReachedException extends DomainException {

    public AccountLimitReachedException(int maxAccounts) {
        super("ACCOUNT_LIMIT_REACHED", "A customer can hold at most " + maxAccounts + " accounts.");
    }
}
