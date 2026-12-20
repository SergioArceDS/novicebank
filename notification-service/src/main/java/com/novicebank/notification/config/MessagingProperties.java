package com.novicebank.notification.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("novicebank.messaging")
record MessagingProperties(
        @NotBlank String transferEventsTopic,
        @NotBlank String deadLetterSuffix,
        @NotNull Duration retryInitialInterval,
        @NotNull Duration retryMaxInterval,
        @Min(0) int maxRetries) {
}
