package com.novicebank.account.application.port.out;

import java.time.Instant;
import java.util.UUID;

public record FundsReleasedEvent(UUID transferId, Instant releasedAt) {
}
