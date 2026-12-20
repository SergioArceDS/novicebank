package com.novicebank.notification.notice;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.DoubleSupplier;

public final class RetryPolicy {

    private static final int MAX_DOUBLINGS = 30;
    private static final long JITTER_FRACTION = 4;

    private final Duration firstDelay;
    private final Duration maxDelay;
    private final DoubleSupplier jitter;

    public RetryPolicy(Duration firstDelay, Duration maxDelay, DoubleSupplier jitter) {
        this.firstDelay = Objects.requireNonNull(firstDelay, "firstDelay");
        this.maxDelay = Objects.requireNonNull(maxDelay, "maxDelay");
        this.jitter = Objects.requireNonNull(jitter, "jitter");
        if (firstDelay.isNegative() || firstDelay.isZero() || maxDelay.compareTo(firstDelay) < 0) {
            throw new IllegalArgumentException("The retry delays must be positive and the maximum not below the first");
        }
    }

    public Instant nextAttemptAt(Instant now, int failedAttempts) {
        int doublings = Math.min(Math.max(failedAttempts, 1) - 1, MAX_DOUBLINGS);
        long delay = Math.min(firstDelay.toMillis() << doublings, maxDelay.toMillis());
        long spread = delay / JITTER_FRACTION;
        return now.plusMillis(delay - Math.round(spread * jitter.getAsDouble()));
    }
}
