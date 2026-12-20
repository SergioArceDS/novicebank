package com.novicebank.gateway.ratelimit;

import com.novicebank.gateway.ratelimit.RateLimitProperties.Limit;
import com.novicebank.gateway.ratelimit.RateLimiter.Decision;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class RateLimiterTest {

    private static final Limit TEN_PER_MINUTE = new Limit(10, Duration.ofMinutes(1));

    private final MutableClock clock = new MutableClock();
    private final RateLimiter limiter = new RateLimiter(TEN_PER_MINUTE, clock);

    @Test
    void allowsABurstUpToTheCapacityAndThenAsksToWaitForTheNextToken() {
        assertThat(acquire("alice", 10)).allMatch(Decision::allowed);

        Decision rejected = limiter.tryAcquire("alice");

        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.retryAfter()).isEqualTo(Duration.ofSeconds(6));
        assertThat(rejected.retryAfterSeconds()).isEqualTo(6);
    }

    @Test
    void refillsOneTokenPerIntervalAndDoesNotCountRejectedRequests() {
        acquire("alice", 10);
        acquire("alice", 5);

        clock.advance(Duration.ofSeconds(6));

        assertThat(limiter.tryAcquire("alice").allowed()).isTrue();
        assertThat(limiter.tryAcquire("alice").allowed()).isFalse();
    }

    @Test
    void roundsTheWaitUpToWholeSeconds() {
        acquire("alice", 10);
        clock.advance(Duration.ofMillis(5_500));

        Decision rejected = limiter.tryAcquire("alice");

        assertThat(rejected.retryAfter()).isEqualTo(Duration.ofMillis(500));
        assertThat(rejected.retryAfterSeconds()).isEqualTo(1);
    }

    @Test
    void keepsASeparateBucketPerKey() {
        acquire("alice", 10);

        assertThat(limiter.tryAcquire("alice").allowed()).isFalse();
        assertThat(limiter.tryAcquire("bob").allowed()).isTrue();
    }

    @Test
    void fillsTheBucketAgainAfterAFullPeriodWithoutRequests() {
        acquire("alice", 10);

        clock.advance(Duration.ofMinutes(1));

        assertThat(acquire("alice", 10)).allMatch(Decision::allowed);
        assertThat(limiter.tryAcquire("alice").allowed()).isFalse();
    }

    @Test
    void forgetsFullBucketsOncePerPeriodAndKeepsTheBusyOnes() {
        acquire("alice", 1);
        acquire("bob", 10);
        clock.advance(Duration.ofSeconds(30));
        acquire("bob", 5);
        acquire("carol", 1);
        assertThat(limiter.trackedKeys()).isEqualTo(3);

        clock.advance(Duration.ofSeconds(30));
        limiter.tryAcquire("dave");

        assertThat(limiter.trackedKeys()).isEqualTo(2);
        assertThat(acquire("bob", 6)).extracting(Decision::allowed)
                .containsExactly(true, true, true, true, true, false);
    }

    @Test
    void neverLetsConcurrentRequestsExceedTheCapacity() throws InterruptedException {
        AtomicInteger allowed = new AtomicInteger();
        try (ExecutorService executor = Executors.newFixedThreadPool(16)) {
            IntStream.range(0, 1_000).forEach(ignored -> executor.execute(() -> {
                if (limiter.tryAcquire("alice").allowed()) {
                    allowed.incrementAndGet();
                }
            }));
        }

        assertThat(allowed).hasValue(10);
    }

    @Test
    void rejectsLimitsThatCouldNeverLetARequestThrough() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Limit(0, Duration.ofMinutes(1)));
        assertThatIllegalArgumentException().isThrownBy(() -> new Limit(10, Duration.ZERO));
    }

    private List<Decision> acquire(String key, int times) {
        return IntStream.range(0, times).mapToObj(ignored -> limiter.tryAcquire(key)).toList();
    }

    private static final class MutableClock extends Clock {

        private Instant now = Instant.parse("2026-12-19T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
