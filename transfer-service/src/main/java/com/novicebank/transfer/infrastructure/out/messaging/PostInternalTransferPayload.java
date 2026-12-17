package com.novicebank.transfer.infrastructure.out.messaging;

import org.jspecify.annotations.Nullable;

record PostInternalTransferPayload(
        String transferId,
        String initiatorId,
        String sourceAccountId,
        String destinationAccountNumber,
        String amount,
        String currency,
        @Nullable String description) {
}
