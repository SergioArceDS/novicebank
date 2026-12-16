package com.novicebank.account.domain.account;

import com.novicebank.account.domain.shared.DomainException;

public class AccountNotActiveException extends DomainException {

    public AccountNotActiveException(AccountStatus status) {
        super("ACCOUNT_NOT_ACTIVE", "The account is " + status + " and cannot receive postings.");
    }
}
