package com.novicebank.clearing.config;

import com.novicebank.clearing.service.FaultPolicy;
import com.novicebank.clearing.service.Pause;
import com.novicebank.clearing.service.RandomSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.concurrent.ThreadLocalRandom;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SimulatorProperties.class)
class SimulatorConfig {

    @Bean
    Clock clock() {
        return Clock.tickMillis(ZoneOffset.UTC);
    }

    @Bean
    RandomSource randomSource() {
        return () -> ThreadLocalRandom.current().nextDouble();
    }

    @Bean
    Pause pause() {
        return duration -> {
            try {
                Thread.sleep(duration);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
    }

    @Bean
    FaultPolicy faultPolicy(SimulatorProperties properties) {
        SimulatorProperties.RandomFaults faults = properties.randomFaults();
        return new FaultPolicy(properties.participantBanks(), properties.lostResponseDelay(),
                faults.unavailableRate(), faults.lostResponseRate(), faults.delayRate(), faults.maxDelay());
    }
}
