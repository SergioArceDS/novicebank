package com.novicebank.transfer.infrastructure.config;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationPredicate;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.mock.http.client.MockClientHttpRequest;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class ObservabilityConfigTest {

    private static final String HTTP_CLIENT = "http.client.requests";

    private final ObservationPredicate predicate = new ObservabilityConfig().skipFrameworkNoise();

    @Test
    void skipsCallsToTheServiceRegistry() {
        assertThat(predicate.test(HTTP_CLIENT, clientCall("http://localhost:8761/eureka/apps/TRANSFER-SERVICE/i1")))
                .isFalse();
    }

    @Test
    void keepsCallsToOtherServices() {
        assertThat(predicate.test(HTTP_CLIENT, clientCall("http://localhost:8081/api/v1/transfer-eligibility-checks")))
                .isTrue();
    }

    @Test
    void skipsSpringSecurityAndScheduledTaskObservations() {
        assertThat(predicate.test("spring.security.filterchains", new Observation.Context())).isFalse();
        assertThat(predicate.test("tasks.scheduled.execution", new Observation.Context())).isFalse();
        assertThat(predicate.test("http.server.requests", new Observation.Context())).isTrue();
    }

    private static ClientRequestObservationContext clientCall(String uri) {
        return new ClientRequestObservationContext(new MockClientHttpRequest(HttpMethod.PUT, URI.create(uri)));
    }
}
