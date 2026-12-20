package com.novicebank.gateway.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

@TestConfiguration(proxyBeanMethods = false)
public class FrozenClock {

    private static final Instant NOW = Instant.parse("2026-12-19T10:00:00Z");

    @Bean
    @Primary
    Clock frozenClock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }
}
