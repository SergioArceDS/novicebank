package com.novicebank.account.infrastructure.in.web;

import com.novicebank.account.application.port.in.AccountView;

import java.time.Instant;
import java.util.UUID;

record AccountResponse(
        UUID id,
        String number,
        String currency,
        String status,
        String balance,
        String availableBalance,
        Instant openedAt) {

    static AccountResponse from(AccountView view) {
        return new AccountResponse(view.id(), view.number(), view.currency(), view.status(), view.balance(),
                view.availableBalance(), view.openedAt());
    }
}
