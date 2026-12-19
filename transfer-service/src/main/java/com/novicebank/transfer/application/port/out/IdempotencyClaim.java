package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.application.port.in.IdempotencyKey;

import java.time.Instant;

public record IdempotencyClaim(
        String ownerId,
        String operation,
        IdempotencyKey key,
        String requestHash,
        Instant createdAt) {
}
