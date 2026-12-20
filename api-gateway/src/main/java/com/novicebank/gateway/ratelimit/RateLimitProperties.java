package com.novicebank.gateway.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

@ConfigurationProperties("novicebank.gateway.rate-limit")
public record RateLimitProperties(Limit general, Limit transferCreation) {

    public RateLimitProperties {
        Objects.requireNonNull(general, "novicebank.gateway.rate-limit.general is required");
        Objects.requireNonNull(transferCreation, "novicebank.gateway.rate-limit.transfer-creation is required");
    }

    public record Limit(int capacity, Duration period) {

        public Limit {
            if (capacity < 1) {
                throw new IllegalArgumentException("A rate limit needs a capacity of at least 1 request");
            }
            if (period == null || period.isNegative() || period.isZero()) {
                throw new IllegalArgumentException("A rate limit needs a positive period");
            }
        }
    }
}
