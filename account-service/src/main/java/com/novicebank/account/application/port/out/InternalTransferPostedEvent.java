package com.novicebank.account.application.port.out;

import java.time.Instant;
import java.util.UUID;

public record InternalTransferPostedEvent(
        UUID transferId,
        UUID ledgerTransactionId,
        UUID sourceAccountId,
        String sourceOwnerId,
        UUID destinationAccountId,
        String destinationOwnerId,
        String amount,
        String currency,
        Instant postedAt) {
}
