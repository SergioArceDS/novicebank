package com.novicebank.notification.notice;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class RetryPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-20T10:00:00Z");

    @Test
    void doublesFromTheFirstDelayUpToTheMaximum() {
        RetryPolicy policy = new RetryPolicy(Duration.ofSeconds(10), Duration.ofMinutes(10), () -> 0.0);

        assertThat(policy.nextAttemptAt(NOW, 1)).isEqualTo(NOW.plusSeconds(10));
        assertThat(policy.nextAttemptAt(NOW, 2)).isEqualTo(NOW.plusSeconds(20));
        assertThat(policy.nextAttemptAt(NOW, 6)).isEqualTo(NOW.plusSeconds(320));
        assertThat(policy.nextAttemptAt(NOW, 7)).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
        assertThat(policy.nextAttemptAt(NOW, 500)).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
    }

    @Test
    void jitterShortensTheDelayByAtMostAQuarter() {
        RetryPolicy policy = new RetryPolicy(Duration.ofSeconds(10), Duration.ofMinutes(10), () -> 0.999_999);

        assertThat(policy.nextAttemptAt(NOW, 1)).isEqualTo(NOW.plusMillis(7_500));
        assertThat(policy.nextAttemptAt(NOW, 50)).isEqualTo(NOW.plus(Duration.ofSeconds(450)));
    }

    @Test
    void rejectsInconsistentDelays() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RetryPolicy(Duration.ZERO, Duration.ofMinutes(10), () -> 0.0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RetryPolicy(Duration.ofMinutes(10), Duration.ofSeconds(10), () -> 0.0));
    }
}
