package com.novicebank.transfer.application.port.out;

import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

public interface SagaTracing {

    @Nullable String currentTraceparent();

    <T> T continueTrace(@Nullable String traceparent, String spanName, Supplier<T> action);
}
