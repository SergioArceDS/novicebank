package com.novicebank.transfer.domain.transfer;

import java.util.Objects;
import java.util.UUID;

public record CreditedAccount(UUID accountId, CustomerId owner) {

    public CreditedAccount {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(owner, "owner");
    }
}
