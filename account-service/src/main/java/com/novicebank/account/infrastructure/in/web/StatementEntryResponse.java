package com.novicebank.account.infrastructure.in.web;

import com.novicebank.account.application.port.in.StatementEntryView;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

record StatementEntryResponse(
        UUID id,
        long sequence,
        String type,
        String direction,
        String amount,
        String currency,
        String balanceAfter,
        String description,
        @Nullable String counterpartyAccountNumber,
        @Nullable String counterpartyBankCode,
        @Nullable UUID transferId,
        Instant postedAt) {

    static StatementEntryResponse from(StatementEntryView view) {
        return new StatementEntryResponse(view.id(), view.sequence(), view.type(), view.direction(), view.amount(),
                view.currency(), view.balanceAfter(), view.description(), view.counterpartyAccountNumber(),
                view.counterpartyBankCode(), view.transferId(), view.postedAt());
    }
}
