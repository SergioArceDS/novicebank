package com.novicebank.account.application.port.in;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.OwnerId;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

public record StatementRequest(
        OwnerId owner,
        AccountId accountId,
        int limit,
        @Nullable Long beforeSequence,
        @Nullable Instant from,
        @Nullable Instant to) {

    public StatementRequest {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(accountId, "accountId");
    }
}
