package com.novicebank.account.infrastructure.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

@Validated
@ConfigurationProperties("novicebank.demo.deposits")
public record DemoDepositProperties(boolean enabled, @NotNull @Positive BigDecimal maxAmount, @Min(1) int maxPerDay) {
}
