package com.novicebank.transfer.domain.transfer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class NetworkRetryPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-20T10:15:00Z");
    private static final Instant FAR_DEADLINE = NOW.plus(Duration.ofDays(1));
    private static final NetworkRetryPolicy POLICY = new NetworkRetryPolicy(Duration.ofSeconds(10),
            Duration.ofSeconds(5), Duration.ofMinutes(2), Duration.ofMinutes(15));

    @Test
    void retriesTheDispatchAfterTheConfiguredDelay() {
        assertThat(POLICY.nextDispatchAt(NOW)).isEqualTo(NOW.plusSeconds(10));
    }

    @Test
    void rf08_1_queriesFirstAfterFiveSecondsAndGivesUpAfterFifteenMinutes() {
        assertThat(POLICY.firstQueryAt(NOW)).isEqualTo(NOW.plusSeconds(5));
        assertThat(POLICY.reconciliationDeadline(NOW)).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
    }

    @ParameterizedTest
    @CsvSource({"1, 5", "2, 10", "3, 20", "4, 40", "5, 80", "6, 120", "7, 120", "1000, 120"})
    void rf08_6_doublesTheIntervalUpToTwoMinutes(int queriesMade, long expectedSeconds) {
        assertThat(POLICY.intervalAfter(queriesMade)).isEqualTo(Duration.ofSeconds(expectedSeconds));
        assertThat(POLICY.nextQueryAt(NOW, queriesMade, 0, FAR_DEADLINE)).isEqualTo(NOW.plusSeconds(expectedSeconds));
    }

    @Test
    void rf08_6_shortensTheIntervalByAtMostAFifthWithTheJitter() {
        Instant shortest = POLICY.nextQueryAt(NOW, 6, 0.999999, FAR_DEADLINE);

        assertThat(shortest).isAfterOrEqualTo(NOW.plusSeconds(96)).isBefore(NOW.plusSeconds(120));
        assertThat(POLICY.nextQueryAt(NOW, 6, 0.5, FAR_DEADLINE)).isEqualTo(NOW.plusSeconds(108));
    }

    @Test
    void neverSchedulesAQueryAfterTheDeadline() {
        Instant deadline = NOW.plusSeconds(30);

        assertThat(POLICY.nextQueryAt(NOW, 6, 0, deadline)).isEqualTo(deadline);
    }

    @ParameterizedTest
    @ValueSource(doubles = {-0.1, 1.0, 1.5})
    void refusesAJitterOutsideZeroToOne(double jitter) {
        assertThatIllegalArgumentException().isThrownBy(() -> POLICY.nextQueryAt(NOW, 1, jitter, FAR_DEADLINE));
    }

    @Test
    void refusesInvalidDurations() {
        assertThatIllegalArgumentException().isThrownBy(() -> new NetworkRetryPolicy(Duration.ZERO,
                Duration.ofSeconds(5), Duration.ofMinutes(2), Duration.ofMinutes(15)));
        assertThatIllegalArgumentException().isThrownBy(() -> new NetworkRetryPolicy(Duration.ofSeconds(10),
                Duration.ofMinutes(3), Duration.ofMinutes(2), Duration.ofMinutes(15)));
        assertThatIllegalArgumentException().isThrownBy(() -> POLICY.nextQueryAt(NOW, 0, 0, FAR_DEADLINE));
    }
}
