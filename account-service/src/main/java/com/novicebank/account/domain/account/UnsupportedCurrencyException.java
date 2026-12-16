package com.novicebank.account.domain.account;

import com.novicebank.account.domain.shared.DomainException;

public class UnsupportedCurrencyException extends DomainException {

    public UnsupportedCurrencyException(String currency) {
        super("UNSUPPORTED_CURRENCY", "The currency " + currency + " is not supported.");
    }
}
