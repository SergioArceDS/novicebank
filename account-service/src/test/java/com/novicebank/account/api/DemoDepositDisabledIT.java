package com.novicebank.account.api;

import com.novicebank.account.api.support.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = "novicebank.demo.deposits.enabled=false")
class DemoDepositDisabledIT extends ApiIntegrationTest {

    @Test
    void ca02_7_behavesAsIfTheEndpointDidNotExist() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");

        assertThat(deposit(alice, account, "100.00", "USD", UUID.randomUUID()))
                .hasStatus(404)
                .bodyJson().extractingPath("$.code").isEqualTo("NOT_FOUND");
    }
}
