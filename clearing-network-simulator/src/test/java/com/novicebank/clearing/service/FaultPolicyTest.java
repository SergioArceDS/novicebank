package com.novicebank.clearing.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class FaultPolicyTest {

    private final FaultPolicy policy = new FaultPolicy(Set.of("NOVBNK01"), Duration.ofSeconds(5), 0.1, 0.2, 0.3,
            Duration.ofSeconds(2));

    @Test
    void picksTheFaultWhoseRateBandContainsTheRoll() {
        assertThat(policy.randomFault(rolls(0.05))).isInstanceOf(Fault.Unavailable.class);
        assertThat(policy.randomFault(rolls(0.15))).isInstanceOf(Fault.LostResponse.class);
        assertThat(policy.randomFault(rolls(0.45, 0.5))).isEqualTo(new Fault.Delay(Duration.ofSeconds(1)));
        assertThat(policy.randomFault(rolls(0.7))).isInstanceOf(Fault.None.class);
    }

    @Test
    void neverFailsWhenAllRatesAreZero() {
        FaultPolicy reliable = new FaultPolicy(Set.of("NOVBNK01"), Duration.ofSeconds(5), 0, 0, 0,
                Duration.ofSeconds(2));

        assertThat(reliable.randomFault(rolls(0.0))).isInstanceOf(Fault.None.class);
    }

    @Test
    void knowsWhichBanksTakePartInTheNetwork() {
        assertThat(policy.isParticipant("NOVBNK01")).isTrue();
        assertThat(policy.isParticipant("ZZZZZZ99")).isFalse();
    }

    private static RandomSource rolls(Double... values) {
        Deque<Double> queue = new ArrayDeque<>(List.of(values));
        return queue::pop;
    }
}
