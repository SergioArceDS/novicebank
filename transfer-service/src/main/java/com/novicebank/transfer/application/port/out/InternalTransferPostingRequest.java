package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.domain.transfer.AccountNumber;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public record InternalTransferPostingRequest(
        UUID transferId,
        String initiatorId,
        UUID sourceAccountId,
        AccountNumber destinationAccountNumber,
        String amount,
        String currency,
        @Nullable String description) {
}
