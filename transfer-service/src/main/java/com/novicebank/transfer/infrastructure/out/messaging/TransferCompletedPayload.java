package com.novicebank.transfer.infrastructure.out.messaging;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

record TransferCompletedPayload(
        String transferId,
        String type,
        String initiatorId,
        String sourceAccountId,
        String destinationAccountNumberMasked,
        @Nullable String destinationOwnerId,
        @Nullable String destinationAccountId,
        @Nullable String destinationBankCode,
        String amount,
        String currency,
        Instant completedAt) {
}
