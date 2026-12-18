package com.novicebank.e2e;

import com.novicebank.e2e.support.E2eTest;
import com.novicebank.e2e.support.ServiceProcess;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class ServiceDiscoveryE2eIT extends E2eTest {

    private static final Duration REGISTRATION_TIMEOUT = Duration.ofSeconds(30);

    @Test
    void registersEveryServiceInstanceAsUpWithItsOwnPort() {
        await().atMost(REGISTRATION_TIMEOUT).untilAsserted(() -> {
            for (ServiceProcess accountService : environment.accountServices()) {
                assertRegistered("ACCOUNT-SERVICE", accountService);
            }
            assertRegistered("TRANSFER-SERVICE", environment.transferService());
            assertRegistered("API-GATEWAY", environment.apiGateway());
        });
    }

    private static void assertRegistered(String application, ServiceProcess service) {
        assertThat(environment.registry().instance(application, service))
                .as("%s on port %s in the registry", application, service.baseUrl().getPort())
                .hasValueSatisfying(instance -> {
                    assertThat(instance.get("status").asString()).isEqualTo("UP");
                    assertThat(instance.get("hostName").asString()).isEqualTo("localhost");
                });
    }
}
