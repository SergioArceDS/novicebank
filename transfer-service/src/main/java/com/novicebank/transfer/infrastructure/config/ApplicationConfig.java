package com.novicebank.transfer.infrastructure.config;

import com.novicebank.transfer.domain.transfer.NetworkRetryPolicy;
import com.novicebank.transfer.domain.transfer.TransferLimits;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.time.ZoneOffset;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties({TransfersProperties.class, AccountServiceProperties.class,
        IdempotencyProperties.class, MessagingProperties.class, ClearingNetworkProperties.class,
        InterbankProperties.class})
class ApplicationConfig {

    @Bean
    Clock clock() {
        return Clock.tickMillis(ZoneOffset.UTC);
    }

    @Bean
    NetworkRetryPolicy networkRetryPolicy(InterbankProperties properties) {
        return new NetworkRetryPolicy(properties.dispatchRetryDelay(), properties.firstQueryDelay(),
                properties.maxQueryInterval(), properties.reconciliationWindow());
    }

    @Bean
    TransferLimits transferLimits(TransfersProperties properties) {
        return new TransferLimits(properties.maxAmount());
    }
}
