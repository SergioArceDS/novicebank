package com.novicebank.e2e;

import com.novicebank.e2e.support.CircuitBreakers;
import com.novicebank.e2e.support.E2eTest;
import com.novicebank.e2e.support.ServiceLogs;
import com.novicebank.e2e.support.ServiceProcess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.novicebank.e2e.support.Customer.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class InstanceFailoverE2eIT extends E2eTest {

    private static final int REQUESTS = 10;
    private static final long ONE_REGISTRY_REFRESH = 1;
    private static final String ACCOUNT_QUERY = "\"GET /api/v1/accounts HTTP/1.1\"";
    private static final Duration PARTITION_FAILOVER_TIMEOUT = Duration.ofSeconds(30);

    @AfterEach
    void restoreInstances() {
        environment.startAccountServices();
    }

    @Test
    void spreadsQueriesEvenlyAcrossBothAccountInstances() {
        List<Long> before = queriesPerInstance();

        for (int i = 0; i < REQUESTS; i++) {
            assertThat(alice.listAccounts().statusCode()).isEqualTo(200);
        }

        List<Long> after = queriesPerInstance();
        long first = after.get(0) - before.get(0);
        long second = after.get(1) - before.get(1);
        assertThat(first + second).isEqualTo(REQUESTS);
        assertThat(List.of(first, second)).allSatisfy(served ->
                assertThat(served).isBetween(REQUESTS / 2L - ONE_REGISTRY_REFRESH, REQUESTS / 2L + ONE_REGISTRY_REFRESH));
    }

    @Test
    void keepsServingWhileACrashedInstanceIsStillRegistered() {
        UUID source = alice.openAccountWith("100.00");
        UUID destination = bob.openAccount();
        String destinationNumber = bob.numberOf(destination);
        ServiceProcess survivor = environment.accountServices().get(0);
        ServiceProcess crashed = environment.accountServices().get(1);
        long survivorQueriesBefore = queries(survivor);

        crashed.crash();

        assertThat(environment.registry().isUp("ACCOUNT-SERVICE", crashed))
                .as("the crashed instance is still announced by Eureka")
                .isTrue();
        for (int i = 0; i < REQUESTS; i++) {
            assertThat(alice.listAccounts().statusCode()).isEqualTo(200);
        }
        assertThat(queries(survivor) - survivorQueriesBefore).isEqualTo(REQUESTS);
        for (int i = 0; i < REQUESTS; i++) {
            HttpResponse<String> rejected = alice.transfer(UUID.randomUUID(), destinationNumber, "1.00",
                    UUID.randomUUID());
            assertThat(rejected.statusCode()).as(rejected.body()).isEqualTo(422);
            assertThat(json(rejected).get("code").asString()).isEqualTo("SOURCE_ACCOUNT_NOT_FOUND");
        }
        assertThat(environment.transferCircuitBreakers().state(CircuitBreakers.ACCOUNT_SERVICE)).isEqualTo("CLOSED");
        assertThat(ServiceLogs.lines(environment.apiGateway()))
                .anyMatch(line -> line.contains("retrying once on the next instance"));

        HttpResponse<String> accepted = alice.transfer(source, destinationNumber, "40.00", UUID.randomUUID());
        assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(202);
        UUID id = UUID.fromString(json(accepted).get("id").asString());
        assertThat(awaitFinal(id).get("status").asString()).isEqualTo("COMPLETED");
        assertThat(alice.balanceOf(source)).isEqualTo("60.00");
        assertThat(bob.balanceOf(destination)).isEqualTo("40.00");
    }

    private static JsonNode awaitFinal(UUID id) {
        return await().atMost(PARTITION_FAILOVER_TIMEOUT).pollInterval(Duration.ofMillis(500))
                .until(() -> json(alice.getTransfer(id)),
                        transfer -> !transfer.get("status").asString().equals("PENDING"));
    }

    private static List<Long> queriesPerInstance() {
        return environment.accountServices().stream().map(InstanceFailoverE2eIT::queries).toList();
    }

    private static long queries(ServiceProcess accountService) {
        if (!Files.exists(accountService.accessLog())) {
            return 0;
        }
        return ServiceLogs.content(accountService.accessLog()).lines()
                .filter(line -> line.contains(ACCOUNT_QUERY))
                .count();
    }
}
