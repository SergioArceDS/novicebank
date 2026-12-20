package com.novicebank.notification.config;

import com.novicebank.notification.client.KeycloakProperties;
import com.novicebank.notification.client.SenderProperties;
import com.novicebank.notification.notice.RetryPolicy;
import com.novicebank.notification.service.NoticesProperties;
import com.novicebank.notification.service.RetentionProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.concurrent.ThreadLocalRandom;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties({MessagingProperties.class, NoticesProperties.class, KeycloakProperties.class,
        SenderProperties.class, RetentionProperties.class})
class ApplicationConfig {

    @Bean
    Clock clock() {
        return Clock.tickMillis(ZoneOffset.UTC);
    }

    @Bean
    RetryPolicy retryPolicy(NoticesProperties properties) {
        return new RetryPolicy(properties.firstRetryDelay(), properties.maxRetryDelay(),
                () -> ThreadLocalRandom.current().nextDouble());
    }
}
