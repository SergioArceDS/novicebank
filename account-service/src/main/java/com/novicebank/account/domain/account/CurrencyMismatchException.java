package com.novicebank.account.domain.account;

import com.novicebank.account.domain.shared.DomainException;

import java.util.Currency;

public class CurrencyMismatchException extends DomainException {

    public CurrencyMismatchException(Currency accountCurrency, String requestedCurrency) {
        super("CURRENCY_MISMATCH",
                "The account operates in " + accountCurrency.getCurrencyCode() + ", not in " + requestedCurrency + ".");
    }
}
