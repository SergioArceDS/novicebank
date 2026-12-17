package com.novicebank.transfer.infrastructure.config;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("novicebank.idempotency")
public record IdempotencyProperties(@NotNull Duration retention, @NotNull Duration inProgressWait,
                                    @NotNull Duration purgeInterval) {
}
