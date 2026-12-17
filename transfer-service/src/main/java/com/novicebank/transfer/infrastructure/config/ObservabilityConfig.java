package com.novicebank.transfer.infrastructure.config;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ObservabilityConfig {

    private static final String SPRING_SECURITY_PREFIX = "spring.security.";
    private static final String SCHEDULED_TASK = "tasks.scheduled.execution";

    @Bean
    ObservationPredicate skipFrameworkNoise() {
        return (name, context) -> !name.startsWith(SPRING_SECURITY_PREFIX) && !SCHEDULED_TASK.equals(name);
    }
}
