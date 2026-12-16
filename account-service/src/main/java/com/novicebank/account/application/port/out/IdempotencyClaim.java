package com.novicebank.account.application.port.out;

import com.novicebank.account.application.port.in.IdempotencyKey;
import com.novicebank.account.domain.account.OwnerId;

import java.time.Instant;

public record IdempotencyClaim(
        OwnerId owner,
        String operation,
        IdempotencyKey key,
        String requestHash,
        Instant createdAt) {
}
