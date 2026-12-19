package com.novicebank.account.infrastructure.config;

import com.novicebank.account.domain.account.AccountOpeningPolicy;
import com.novicebank.account.domain.ledger.DemoDepositPolicy;
import com.novicebank.account.domain.transfer.InterbankTransferPolicy;
import com.novicebank.account.domain.transfer.InternalTransferPolicy;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.random.RandomGenerator;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties({AccountsProperties.class, DemoDepositProperties.class, IdempotencyProperties.class,
        MessagingProperties.class})
class ApplicationConfig {

    @Bean
    Clock clock() {
        return Clock.tickMillis(ZoneOffset.UTC);
    }

    @Bean
    RandomGenerator accountNumberRandom() {
        return new SecureRandom();
    }

    @Bean
    AccountOpeningPolicy accountOpeningPolicy(AccountsProperties properties) {
        return new AccountOpeningPolicy(properties.supportedCurrencies(), properties.maxPerCustomer());
    }

    @Bean
    DemoDepositPolicy demoDepositPolicy(DemoDepositProperties properties) {
        return new DemoDepositPolicy(properties.maxAmount(), properties.maxPerDay());
    }

    @Bean
    InternalTransferPolicy internalTransferPolicy() {
        return new InternalTransferPolicy();
    }

    @Bean
    InterbankTransferPolicy interbankTransferPolicy() {
        return new InterbankTransferPolicy();
    }
}
