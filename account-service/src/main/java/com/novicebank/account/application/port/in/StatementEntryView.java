package com.novicebank.account.application.port.in;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

public record StatementEntryView(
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
}
