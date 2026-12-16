package com.novicebank.account.domain.account;

import java.util.Currency;
import java.util.Objects;
import java.util.Set;

public final class AccountOpeningPolicy {

    private final Set<Currency> supportedCurrencies;
    private final int maxAccountsPerOwner;

    public AccountOpeningPolicy(Set<Currency> supportedCurrencies, int maxAccountsPerOwner) {
        Objects.requireNonNull(supportedCurrencies, "supportedCurrencies");
        if (supportedCurrencies.isEmpty()) {
            throw new IllegalArgumentException("At least one currency must be supported");
        }
        if (maxAccountsPerOwner < 1) {
            throw new IllegalArgumentException("The account limit must be at least 1");
        }
        this.supportedCurrencies = Set.copyOf(supportedCurrencies);
        this.maxAccountsPerOwner = maxAccountsPerOwner;
    }

    public Currency supportedCurrency(String code) {
        return supportedCurrencies.stream()
                .filter(currency -> currency.getCurrencyCode().equals(code))
                .findFirst()
                .orElseThrow(() -> new UnsupportedCurrencyException(code));
    }

    public void ensureCanOpenAnother(long accountsAlreadyOpen) {
        if (accountsAlreadyOpen >= maxAccountsPerOwner) {
            throw new AccountLimitReachedException(maxAccountsPerOwner);
        }
    }
}
