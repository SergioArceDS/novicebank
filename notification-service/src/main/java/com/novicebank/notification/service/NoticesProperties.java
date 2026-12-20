package com.novicebank.notification.service;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("novicebank.notices")
public record NoticesProperties(
        @NotNull Duration dispatchInterval,
        @Min(1) int batchSize,
        @NotNull Duration claimLease,
        @NotNull Duration firstRetryDelay,
        @NotNull Duration maxRetryDelay,
        @NotNull Duration giveUpAfter) {
}
