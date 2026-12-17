package com.novicebank.transfer.application.port.in;

import java.util.Objects;

public record IdempotentResult<T>(T value, boolean replayed) {

    public IdempotentResult {
        Objects.requireNonNull(value, "value");
    }

    public static <T> IdempotentResult<T> executed(T value) {
        return new IdempotentResult<>(value, false);
    }

    public static <T> IdempotentResult<T> replayed(T value) {
        return new IdempotentResult<>(value, true);
    }
}
