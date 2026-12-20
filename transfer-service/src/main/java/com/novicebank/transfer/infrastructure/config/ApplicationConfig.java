package com.novicebank.transfer.infrastructure.config;

import com.novicebank.transfer.application.port.in.NetworkConcurrency;
import com.novicebank.transfer.domain.transfer.NetworkRetryPolicy;
import com.novicebank.transfer.domain.transfer.TransferLimits;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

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
    ThreadPoolTaskScheduler taskScheduler(ThreadPoolTaskSchedulerBuilder builder) {
        ThreadPoolTaskScheduler scheduler = builder.build();
        scheduler.setVirtualThreads(true);
        return scheduler;
    }

    @Bean
    NetworkConcurrency networkConcurrency(InterbankProperties properties) {
        return new NetworkConcurrency(properties.maxDispatchesInFlight(), properties.maxQueriesInFlight());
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
