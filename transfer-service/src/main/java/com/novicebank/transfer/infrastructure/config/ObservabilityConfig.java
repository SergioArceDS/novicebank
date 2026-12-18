package com.novicebank.transfer.infrastructure.config;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.observation.ClientRequestObservationContext;

@Configuration(proxyBeanMethods = false)
class ObservabilityConfig {

    private static final String SPRING_SECURITY_PREFIX = "spring.security.";
    private static final String SCHEDULED_TASK = "tasks.scheduled.execution";
    private static final String DISCOVERY_PATH = "/eureka/";

    @Bean
    ObservationPredicate skipFrameworkNoise() {
        return (name, context) -> !name.startsWith(SPRING_SECURITY_PREFIX) && !SCHEDULED_TASK.equals(name)
                && !isDiscoveryCall(context);
    }

    private static boolean isDiscoveryCall(Observation.Context context) {
        if (context instanceof ClientRequestObservationContext clientContext) {
            ClientHttpRequest request = clientContext.getCarrier();
            return request != null && request.getURI().getPath().startsWith(DISCOVERY_PATH);
        }
        return false;
    }
}
