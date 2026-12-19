package com.novicebank.account.application.port.out;

import java.time.Instant;
import java.util.UUID;

public record FundsReservedEvent(
        UUID transferId,
        UUID holdId,
        UUID sourceAccountId,
        String amount,
        String currency,
        Instant reservedAt) {
}
