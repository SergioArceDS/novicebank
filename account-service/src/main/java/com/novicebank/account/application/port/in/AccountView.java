package com.novicebank.account.application.port.in;

import com.novicebank.account.domain.account.Account;

import java.time.Instant;
import java.util.UUID;

public record AccountView(
        UUID id,
        String number,
        String currency,
        String status,
        String balance,
        String availableBalance,
        Instant openedAt) {

    public static AccountView from(Account account) {
        return new AccountView(
                account.id().value(),
                account.number().value(),
                account.currency().getCurrencyCode(),
                account.status().name(),
                account.balance().toPlainString(),
                account.availableBalance().toPlainString(),
                account.openedAt());
    }
}
