package com.novicebank.account.infrastructure.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.Currency;
import java.util.Set;

@Validated
@ConfigurationProperties("novicebank.accounts")
public record AccountsProperties(@NotEmpty Set<Currency> supportedCurrencies, @Min(1) int maxPerCustomer) {
}
