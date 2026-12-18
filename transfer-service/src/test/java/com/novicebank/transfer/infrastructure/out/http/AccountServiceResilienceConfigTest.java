package com.novicebank.transfer.infrastructure.out.http;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import static com.novicebank.transfer.infrastructure.out.http.AccountServiceResilienceConfig.isServiceFailure;
import static com.novicebank.transfer.infrastructure.out.http.AccountServiceResilienceConfig.isTransient;
import static org.assertj.core.api.Assertions.assertThat;

class AccountServiceResilienceConfigTest {

    @Test
    void retriesAndRecordsAConnectionErrorOrATimeout() {
        ResourceAccessException failure = new ResourceAccessException("Connection refused");

        assertThat(isTransient(failure)).isTrue();
        assertThat(isServiceFailure(failure)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {502, 503, 504})
    void retriesAndRecordsAGatewayOrAvailabilityError(int status) {
        HttpServerErrorException failure = HttpServerErrorException.create(HttpStatus.valueOf(status), "", null,
                null, null);

        assertThat(isTransient(failure)).isTrue();
        assertThat(isServiceFailure(failure)).isTrue();
    }

    @Test
    void recordsAnInternalErrorWithoutRetryingIt() {
        HttpServerErrorException failure = HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR, "",
                null, null, null);

        assertThat(isTransient(failure)).isFalse();
        assertThat(isServiceFailure(failure)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404, 409, 429})
    void neitherRetriesNorRecordsAClientError(int status) {
        HttpClientErrorException failure = HttpClientErrorException.create(HttpStatus.valueOf(status), "", null,
                null, null);

        assertThat(isTransient(failure)).isFalse();
        assertThat(isServiceFailure(failure)).isFalse();
    }

    @Test
    void neitherRetriesNorRecordsAnOpenCircuitOrAMissingInstance() {
        CallNotPermittedException openCircuit = CallNotPermittedException.createCallNotPermittedException(
                CircuitBreaker.ofDefaults("test"));
        IllegalStateException noInstance = new IllegalStateException("No instances available for account-service");

        assertThat(isTransient(openCircuit)).isFalse();
        assertThat(isServiceFailure(openCircuit)).isFalse();
        assertThat(isTransient(noInstance)).isFalse();
        assertThat(isServiceFailure(noInstance)).isFalse();
    }
}
