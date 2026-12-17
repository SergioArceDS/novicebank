package com.novicebank.transfer.infrastructure.config;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.Duration;

@Validated
@ConfigurationProperties("novicebank.transfers")
public record TransfersProperties(@NotNull @Positive BigDecimal maxAmount, @NotNull Duration stuckAfter,
                                  @NotNull Duration stuckCheckInterval) {
}
