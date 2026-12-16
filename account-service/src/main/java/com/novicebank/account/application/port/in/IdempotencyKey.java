package com.novicebank.account.application.port.in;

import java.util.Objects;
import java.util.UUID;

public record IdempotencyKey(UUID value) {

    public IdempotencyKey {
        Objects.requireNonNull(value, "value");
    }
}
