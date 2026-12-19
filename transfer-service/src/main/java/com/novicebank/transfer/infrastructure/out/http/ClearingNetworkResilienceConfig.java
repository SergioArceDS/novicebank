package com.novicebank.transfer.infrastructure.out.http;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.common.circuitbreaker.configuration.CircuitBreakerConfigCustomizer;
import io.github.resilience4j.common.retry.configuration.RetryConfigCustomizer;
import io.github.resilience4j.retry.RetryConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;

import static com.novicebank.transfer.infrastructure.out.http.ClearingNetworkClient.CIRCUIT_BREAKER;
import static com.novicebank.transfer.infrastructure.out.http.ClearingNetworkClient.SUBMIT_RETRY;

@Configuration(proxyBeanMethods = false)
class ClearingNetworkResilienceConfig {

    @Bean
    RetryConfigCustomizer clearingNetworkSubmitRetry() {
        return RetryConfigCustomizer.of(SUBMIT_RETRY, retry -> ((RetryConfig.Builder<?>) retry)
                .retryOnException(ClearingNetworkResilienceConfig::surelyNotProcessed));
    }

    @Bean
    CircuitBreakerConfigCustomizer clearingNetworkCircuitBreaker() {
        return CircuitBreakerConfigCustomizer.of(CIRCUIT_BREAKER, circuitBreaker -> circuitBreaker
                .recordException(ClearingNetworkResilienceConfig::isNetworkFailure)
                .ignoreExceptions(BulkheadFullException.class));
    }

    static boolean surelyNotProcessed(Throwable failure) {
        return failure instanceof HttpServerErrorException || isConnectionFailure(failure);
    }

    static boolean isNetworkFailure(Throwable failure) {
        return failure instanceof ResourceAccessException || failure instanceof HttpServerErrorException;
    }

    static boolean isConnectionFailure(Throwable failure) {
        if (!(failure instanceof ResourceAccessException)) {
            return false;
        }
        for (Throwable cause = failure.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException || cause instanceof HttpConnectTimeoutException
                    || cause instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }
}
