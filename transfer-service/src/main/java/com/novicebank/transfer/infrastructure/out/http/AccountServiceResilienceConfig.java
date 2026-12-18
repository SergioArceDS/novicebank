package com.novicebank.transfer.infrastructure.out.http;

import io.github.resilience4j.common.circuitbreaker.configuration.CircuitBreakerConfigCustomizer;
import io.github.resilience4j.common.retry.configuration.RetryConfigCustomizer;
import io.github.resilience4j.retry.RetryConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.util.Set;

import static com.novicebank.transfer.infrastructure.out.http.AccountServiceClient.RESILIENCE_INSTANCE;

@Configuration(proxyBeanMethods = false)
class AccountServiceResilienceConfig {

    private static final Set<Integer> TRANSIENT_STATUSES = Set.of(502, 503, 504);

    @Bean
    RetryConfigCustomizer accountServiceRetry() {
        return RetryConfigCustomizer.of(RESILIENCE_INSTANCE,
                retry -> ((RetryConfig.Builder<?>) retry).retryOnException(AccountServiceResilienceConfig::isTransient));
    }

    @Bean
    CircuitBreakerConfigCustomizer accountServiceCircuitBreaker() {
        return CircuitBreakerConfigCustomizer.of(RESILIENCE_INSTANCE,
                circuitBreaker -> circuitBreaker.recordException(AccountServiceResilienceConfig::isServiceFailure));
    }

    static boolean isTransient(Throwable failure) {
        return failure instanceof ResourceAccessException
                || failure instanceof HttpServerErrorException error
                && TRANSIENT_STATUSES.contains(error.getStatusCode().value());
    }

    static boolean isServiceFailure(Throwable failure) {
        return failure instanceof ResourceAccessException || failure instanceof HttpServerErrorException;
    }
}
