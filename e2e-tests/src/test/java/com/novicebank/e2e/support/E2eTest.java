package com.novicebank.e2e.support;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

public abstract class E2eTest {

    protected static final Duration TIMEOUT = Duration.ofMinutes(2);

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
        for (ServiceProcess service : new ServiceProcess[]{environment.accountService(), environment.transferService()}) {
            String log = ServiceLogs.content(service.log());
            assertThat(Customer.issuedAccountNumbers())
                    .as("full account numbers in the %s log", service.log().getFileName())
                    .noneMatch(log::contains);
            assertThat(Customer.issuedTokens())
                    .as("access tokens in the %s log", service.log().getFileName())
                    .noneMatch(log::contains);
        }
    }
}
