package com.novicebank.transfer.infrastructure.out.http;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;

import static com.novicebank.transfer.infrastructure.out.http.ClearingNetworkResilienceConfig.isConnectionFailure;
import static com.novicebank.transfer.infrastructure.out.http.ClearingNetworkResilienceConfig.isNetworkFailure;
import static com.novicebank.transfer.infrastructure.out.http.ClearingNetworkResilienceConfig.surelyNotProcessed;
import static org.assertj.core.api.Assertions.assertThat;

class ClearingNetworkResilienceConfigTest {

    @Test
    void rf07_12_retriesAndRecordsARefusedConnection() {
        ResourceAccessException refused = new ResourceAccessException("I/O error",
                new ConnectException("Connection refused"));
        ResourceAccessException connectTimeout = new ResourceAccessException("I/O error",
                new HttpConnectTimeoutException("HTTP connect timed out"));

        assertThat(isConnectionFailure(refused)).isTrue();
        assertThat(surelyNotProcessed(refused)).isTrue();
        assertThat(surelyNotProcessed(connectTimeout)).isTrue();
        assertThat(isNetworkFailure(refused)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 502, 503, 504})
    void rf07_12_retriesAndRecordsAServerError(int status) {
        HttpServerErrorException failure = HttpServerErrorException.create(HttpStatus.valueOf(status), "", null,
                null, null);

        assertThat(surelyNotProcessed(failure)).isTrue();
        assertThat(isNetworkFailure(failure)).isTrue();
    }

    @Test
    void rf07_11_recordsATimeoutWithoutRetryingIt() {
        ResourceAccessException timeout = new ResourceAccessException("I/O error",
                new HttpTimeoutException("request timed out"));

        assertThat(isConnectionFailure(timeout)).isFalse();
        assertThat(surelyNotProcessed(timeout)).isFalse();
        assertThat(isNetworkFailure(timeout)).isTrue();
    }

    @Test
    void neverRetriesAConnectionLostAfterTheRequestWasSent() {
        ResourceAccessException reset = new ResourceAccessException("I/O error", new IOException("Connection reset"));

        assertThat(surelyNotProcessed(reset)).isFalse();
        assertThat(isNetworkFailure(reset)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 404, 409})
    void neitherRetriesNorRecordsAClientError(int status) {
        HttpClientErrorException failure = HttpClientErrorException.create(HttpStatus.valueOf(status), "", null,
                null, null);

        assertThat(surelyNotProcessed(failure)).isFalse();
        assertThat(isNetworkFailure(failure)).isFalse();
    }
}
