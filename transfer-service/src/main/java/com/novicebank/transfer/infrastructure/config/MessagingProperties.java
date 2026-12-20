package com.novicebank.transfer.infrastructure.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("novicebank.messaging")
public record MessagingProperties(
        @NotBlank String ledgerCommandsTopic,
        @NotBlank String ledgerEventsTopic,
        @NotBlank String transferEventsTopic,
        @NotBlank String deadLetterSuffix,
        @NotNull Duration outboxPollInterval,
        @Min(1) int outboxBatchSize,
        @NotNull Duration outboxRetention,
        @NotNull Duration inboxRetention,
        @NotNull Duration purgeInterval,
        @NotNull Duration retryInitialInterval,
        @NotNull Duration retryMaxInterval,
        @Min(0) int maxRetries) {
}
