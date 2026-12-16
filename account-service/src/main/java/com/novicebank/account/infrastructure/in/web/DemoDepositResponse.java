package com.novicebank.account.infrastructure.in.web;

import com.novicebank.account.application.port.in.DemoDepositView;

import java.time.Instant;
import java.util.UUID;

record DemoDepositResponse(
        UUID transactionId,
        UUID accountId,
        String amount,
        String currency,
        String balanceAfter,
        Instant postedAt) {

    static DemoDepositResponse from(DemoDepositView view) {
        return new DemoDepositResponse(view.transactionId(), view.accountId(), view.amount(), view.currency(),
                view.balanceAfter(), view.postedAt());
    }
}
