package com.novicebank.account.domain.ledger;

import java.util.Objects;
import java.util.UUID;

public record LedgerEntryId(UUID value) {

    public LedgerEntryId {
        Objects.requireNonNull(value, "value");
    }

    public static LedgerEntryId newId() {
        return new LedgerEntryId(UUID.randomUUID());
    }
}
