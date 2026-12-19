package com.novicebank.transfer.infrastructure.config;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.time.Duration;

@Validated
@ConfigurationProperties("novicebank.clearing-network")
public record ClearingNetworkProperties(@NotNull URI baseUrl, @NotNull Duration connectTimeout,
                                        @NotNull Duration submitTimeout, @NotNull Duration queryTimeout) {
}
