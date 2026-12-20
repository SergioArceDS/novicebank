package com.novicebank.notification.notice;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record Notice(
        UUID id,
        UUID transferId,
        NoticeType type,
        String recipientId,
        TransferType transferType,
        BigDecimal amount,
        String currency,
        String destinationAccountMasked,
        @Nullable String destinationBankCode,
        @Nullable String rejectionReason,
        Instant occurredAt,
        int attempts,
        Instant createdAt) {

    public Notice {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(recipientId, "recipientId");
        Objects.requireNonNull(transferType, "transferType");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(destinationAccountMasked, "destinationAccountMasked");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
