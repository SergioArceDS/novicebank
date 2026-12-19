package com.novicebank.transfer.domain.transfer;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

public record NetworkRetryPolicy(Duration dispatchRetryDelay, Duration firstQueryDelay, Duration maxQueryInterval,
                                 Duration reconciliationWindow) {

    private static final double MAX_JITTER_SHARE = 0.2;
    private static final int MAX_DOUBLINGS = 20;

    public NetworkRetryPolicy {
        requirePositive(dispatchRetryDelay, "dispatchRetryDelay");
        requirePositive(firstQueryDelay, "firstQueryDelay");
        requirePositive(maxQueryInterval, "maxQueryInterval");
        requirePositive(reconciliationWindow, "reconciliationWindow");
        if (maxQueryInterval.compareTo(firstQueryDelay) < 0) {
            throw new IllegalArgumentException("The longest interval between queries cannot be shorter than the first");
        }
    }

    public Instant nextDispatchAt(Instant now) {
        return now.plus(dispatchRetryDelay);
    }

    Instant firstQueryAt(Instant unknownSince) {
        return unknownSince.plus(firstQueryDelay);
    }

    Instant reconciliationDeadline(Instant unknownSince) {
        return unknownSince.plus(reconciliationWindow);
    }

    Instant nextQueryAt(Instant now, int queriesMade, double jitter, Instant deadline) {
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(deadline, "deadline");
        if (queriesMade < 1) {
            throw new IllegalArgumentException("The next query is scheduled after at least one query");
        }
        if (jitter < 0 || jitter >= 1) {
            throw new IllegalArgumentException("The jitter must be between 0 (inclusive) and 1 (exclusive)");
        }
        Duration interval = intervalAfter(queriesMade);
        long jitterMillis = (long) (interval.toMillis() * MAX_JITTER_SHARE * jitter);
        Instant next = now.plus(interval).minusMillis(jitterMillis);
        return next.isAfter(deadline) ? deadline : next;
    }

    Duration intervalAfter(int queriesMade) {
        int doublings = Math.min(queriesMade - 1, MAX_DOUBLINGS);
        Duration interval = firstQueryDelay.multipliedBy(1L << doublings);
        return interval.compareTo(maxQueryInterval) > 0 ? maxQueryInterval : interval;
    }

    private static void requirePositive(Duration duration, String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
