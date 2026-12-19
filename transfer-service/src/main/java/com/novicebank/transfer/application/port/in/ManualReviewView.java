package com.novicebank.transfer.application.port.in;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

public record ManualReviewView(
        UUID transferId,
        String amount,
        String currency,
        String destinationBankCode,
        String destinationAccountNumber,
        Instant createdAt,
        Instant manualReviewSince,
        int reconciliationAttempts,
        @Nullable String lastNetworkStatus) {
}
