package com.novicebank.account.application.port.in;

import com.novicebank.account.domain.account.OwnerId;

import java.util.Objects;

public record OpenAccountCommand(IdempotencyKey idempotencyKey, OwnerId owner, String currency)
        implements IdempotentCommand {

    public OpenAccountCommand {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(currency, "currency");
    }

    @Override
    public String fingerprint() {
        return "currency=" + currency;
    }
}
