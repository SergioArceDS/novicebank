package com.novicebank.transfer.infrastructure.in.web;

import com.novicebank.transfer.application.port.in.TransferView;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

record TransferResponse(
        UUID id,
        String type,
        String status,
        UUID sourceAccountId,
        @Nullable String destinationBankCode,
        String destinationAccountNumber,
        String amount,
        String currency,
        @Nullable String description,
        @Nullable String rejectionReason,
        Instant createdAt,
        @Nullable Instant completedAt) {

    static TransferResponse from(TransferView view) {
        return new TransferResponse(view.id(), view.type(), view.status(), view.sourceAccountId(),
                view.destinationBankCode(), view.destinationAccountNumber(), view.amount(), view.currency(),
                view.description(), view.rejectionReason(), view.createdAt(), view.completedAt());
    }
}
