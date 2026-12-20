package com.novicebank.gateway.ratelimit;

import com.novicebank.gateway.ratelimit.RateLimitProperties.Limit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

final class RateLimiter {

    private final Clock clock;
    private final long emissionIntervalNanos;
    private final long burstToleranceNanos;
    private final long sweepIntervalNanos;
    private final ConcurrentMap<String, AtomicLong> theoreticalArrivals = new ConcurrentHashMap<>();
    private final AtomicLong nextSweepAt;

    RateLimiter(Limit limit, Clock clock) {
        this.clock = clock;
        this.emissionIntervalNanos = Math.max(1, limit.period().toNanos() / limit.capacity());
        this.burstToleranceNanos = emissionIntervalNanos * (limit.capacity() - 1);
        this.sweepIntervalNanos = limit.period().toNanos();
        this.nextSweepAt = new AtomicLong(now() + sweepIntervalNanos);
    }

    // Token bucket expressed as GCRA: each key keeps the instant its bucket would be full again. A request
    // fits while that instant is at most capacity - 1 intervals ahead; the excess is the time to wait.
    Decision tryAcquire(String key) {
        long now = now();
        evictFullBucketsIfDue(now);
        AtomicLong theoreticalArrival = theoreticalArrivals.computeIfAbsent(key, ignored -> new AtomicLong(now));
        while (true) {
            long current = theoreticalArrival.get();
            long start = Math.max(current, now);
            long excess = start - now - burstToleranceNanos;
            if (excess > 0) {
                return Decision.rejected(Duration.ofNanos(excess));
            }
            if (theoreticalArrival.compareAndSet(current, start + emissionIntervalNanos)) {
                return Decision.ALLOWED;
            }
        }
    }

    int trackedKeys() {
        return theoreticalArrivals.size();
    }

    private void evictFullBucketsIfDue(long now) {
        long due = nextSweepAt.get();
        if (now >= due && nextSweepAt.compareAndSet(due, now + sweepIntervalNanos)) {
            theoreticalArrivals.values().removeIf(arrival -> arrival.get() <= now);
        }
    }

    private long now() {
        return ChronoUnit.NANOS.between(Instant.EPOCH, clock.instant());
    }

    record Decision(boolean allowed, Duration retryAfter) {

        static final Decision ALLOWED = new Decision(true, Duration.ZERO);

        static Decision rejected(Duration retryAfter) {
            return new Decision(false, retryAfter);
        }

        long retryAfterSeconds() {
            long seconds = retryAfter.toSeconds() + (retryAfter.toNanosPart() > 0 ? 1 : 0);
            return Math.max(1, seconds);
        }
    }
}
