package com.novicebank.account.domain.ledger;

import java.util.Objects;
import java.util.UUID;

public record LedgerTransactionId(UUID value) {

    public LedgerTransactionId {
        Objects.requireNonNull(value, "value");
    }

    public static LedgerTransactionId newId() {
        return new LedgerTransactionId(UUID.randomUUID());
    }
}
