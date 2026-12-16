package com.novicebank.account.application.port.in;

import java.time.Instant;
import java.util.UUID;

public record DemoDepositView(
        UUID transactionId,
        UUID accountId,
        String amount,
        String currency,
        String balanceAfter,
        Instant postedAt) {
}
