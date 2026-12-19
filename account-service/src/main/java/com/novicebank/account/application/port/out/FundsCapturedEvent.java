package com.novicebank.account.application.port.out;

import java.time.Instant;
import java.util.UUID;

public record FundsCapturedEvent(
        UUID transferId,
        UUID ledgerTransactionId,
        UUID sourceAccountId,
        String amount,
        String currency,
        Instant postedAt) {
}
