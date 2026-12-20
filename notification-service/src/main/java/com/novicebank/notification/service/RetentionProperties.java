package com.novicebank.notification.service;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("novicebank.retention")
public record RetentionProperties(
        @NotNull Duration finishedNotices,
        @NotNull Duration inboxMessages,
        @NotNull Duration purgeInterval) {
}
