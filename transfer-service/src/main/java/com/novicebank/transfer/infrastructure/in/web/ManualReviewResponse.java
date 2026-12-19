package com.novicebank.transfer.infrastructure.in.web;

import com.novicebank.transfer.application.port.in.ManualReviewView;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

record ManualReviewResponse(
        UUID transferId,
        String amount,
        String currency,
        String destinationBankCode,
        String destinationAccountNumber,
        Instant createdAt,
        Instant manualReviewSince,
        int reconciliationAttempts,
        @Nullable String lastNetworkStatus) {

    static ManualReviewResponse from(ManualReviewView view) {
        return new ManualReviewResponse(view.transferId(), view.amount(), view.currency(), view.destinationBankCode(),
                view.destinationAccountNumber(), view.createdAt(), view.manualReviewSince(),
                view.reconciliationAttempts(), view.lastNetworkStatus());
    }
}
