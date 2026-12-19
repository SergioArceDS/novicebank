package com.novicebank.clearing.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.Set;

@Validated
@ConfigurationProperties("novicebank.simulator")
public record SimulatorProperties(@NotEmpty Set<String> participantBanks, @NotNull Duration lostResponseDelay,
                                  @NotNull @Valid RandomFaults randomFaults) {

    public record RandomFaults(@DecimalMin("0") @DecimalMax("1") double unavailableRate,
                               @DecimalMin("0") @DecimalMax("1") double lostResponseRate,
                               @DecimalMin("0") @DecimalMax("1") double delayRate,
                               @NotNull Duration maxDelay) {

        @AssertTrue(message = "the fault rates must not add up to more than 1")
        public boolean isTotalRateValid() {
            return unavailableRate + lostResponseRate + delayRate <= 1.0;
        }
    }
}
