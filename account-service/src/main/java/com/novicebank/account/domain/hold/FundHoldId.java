package com.novicebank.account.domain.hold;

import java.util.Objects;
import java.util.UUID;

public record FundHoldId(UUID value) {

    public FundHoldId {
        Objects.requireNonNull(value, "value");
    }

    public static FundHoldId newId() {
        return new FundHoldId(UUID.randomUUID());
    }
}
