package com.novicebank.e2e.support;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

public abstract class E2eTest {

    protected static final Duration TIMEOUT = Duration.ofMinutes(2);

    private static final String EMAIL_DOMAIN = "@novicebank.test";

    protected static E2eEnvironment environment;
    protected static Customer alice;
    protected static Customer bob;

    @BeforeAll
    static void startEnvironment() {
        environment = E2eEnvironment.instance();
        environment.start();
        alice = environment.customer("alice");
        bob = environment.customer("bob");
    }

    @AfterAll
    static void rnf04_keepsAccountNumbersAndTokensOutOfTheLogs() {
        List<Path> logs = environment.services().stream()
                .flatMap(service -> Stream.of(service.log(), service.accessLog()))
                .filter(Files::exists)
                .toList();
        for (Path logFile : logs) {
            String log = ServiceLogs.content(logFile);
            assertThat(Customer.issuedAccountNumbers())
                    .as("full account numbers in the %s log", logFile.getFileName())
                    .noneMatch(log::contains);
            assertThat(Customer.issuedTokens())
                    .as("access tokens in the %s log", logFile.getFileName())
                    .noneMatch(log::contains);
            assertThat(log).as("email addresses in the %s log", logFile.getFileName())
                    .doesNotContain(EMAIL_DOMAIN);
        }
    }
}
