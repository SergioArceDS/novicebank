package com.novicebank.account.domain.account;

import com.novicebank.account.domain.shared.ResourceNotFoundException;

public class AccountNotFoundException extends ResourceNotFoundException {

    public AccountNotFoundException() {
        super("ACCOUNT_NOT_FOUND", "The account does not exist.");
    }
}
