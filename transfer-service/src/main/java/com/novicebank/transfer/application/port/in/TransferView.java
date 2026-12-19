package com.novicebank.transfer.application.port.in;

import com.novicebank.transfer.domain.transfer.BankCode;
import com.novicebank.transfer.domain.transfer.Transfer;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

public record TransferView(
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

    public static TransferView from(Transfer transfer) {
        BankCode bankCode = transfer.destinationBankCode();
        return new TransferView(
                transfer.id().value(),
                transfer.type().name(),
                transfer.status().name(),
                transfer.sourceAccountId(),
                bankCode == null ? null : bankCode.value(),
                transfer.maskedDestinationAccountNumber(),
                transfer.amount().toPlainString(),
                transfer.currency().getCurrencyCode(),
                transfer.description(),
                transfer.rejectionReason(),
                transfer.createdAt(),
                transfer.completedAt());
    }
}
