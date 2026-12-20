package com.novicebank.transfer.infrastructure.config;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("novicebank.interbank")
public record InterbankProperties(@NotNull Duration dispatchInterval, @NotNull Duration reconciliationInterval,
                                  @Positive int batchSize, @Positive int maxDispatchesInFlight,
                                  @Positive int maxQueriesInFlight, @NotNull Duration claimLease,
                                  @NotNull Duration dispatchRetryDelay, @NotNull Duration firstQueryDelay,
                                  @NotNull Duration maxQueryInterval, @NotNull Duration reconciliationWindow) {
}
