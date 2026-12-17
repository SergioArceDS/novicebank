package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.application.port.in.IdempotencyKey;
import com.novicebank.transfer.domain.transfer.CustomerId;

import java.time.Instant;

public record IdempotencyClaim(
        CustomerId owner,
        String operation,
        IdempotencyKey key,
        String requestHash,
        Instant createdAt) {
}
