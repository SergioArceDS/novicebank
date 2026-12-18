package com.novicebank.e2e;

import com.novicebank.e2e.support.CircuitBreakers;
import com.novicebank.e2e.support.Customer;
import com.novicebank.e2e.support.E2eTest;
import com.novicebank.e2e.support.ServiceLogs;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.novicebank.e2e.support.Customer.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class ServiceRecoveryE2eIT extends E2eTest {

    private static final Duration CIRCUIT_OPENING_TIMEOUT = Duration.ofSeconds(15);

    @AfterEach
    void restoreServices() {
        environment.resumeKafka();
        environment.startAccountServices();
        environment.startTransferService();
    }

    @Test
    void ca05_8_ca05_3_ca05_11_settlesOrdersAcceptedWhileAccountServiceWasDown() {
        UUID source = alice.openAccountWith("150.00");
        UUID bobs = bob.openAccountWith("50.00");
        UUID destination = bob.openAccount();
        String destinationNumber = bob.numberOf(destination);
        environment.crashAccountServices();

        UUID first = accept(alice.transfer(source, destinationNumber, "150.00", UUID.randomUUID()));
        UUID second = accept(alice.transfer(source, destinationNumber, "150.00", UUID.randomUUID()));
        UUID foreignSource = accept(alice.transfer(bobs, destinationNumber, "10.00", UUID.randomUUID()));

        HttpResponse<String> pending = alice.getTransfer(first);
        assertThat(json(pending).get("status").asString()).isEqualTo("PENDING");
        assertThat(pending.headers().firstValue("Retry-After")).contains("1");
        assertThat(ServiceLogs.lines(environment.transferService()))
                .anyMatch(line -> line.contains("The eligibility check was not available"));
        await().atMost(CIRCUIT_OPENING_TIMEOUT).until(() -> {
            accept(alice.transfer(UUID.randomUUID(), destinationNumber, "1.00", UUID.randomUUID()));
            return environment.transferCircuitBreakers().state(CircuitBreakers.ACCOUNT_SERVICE).equals("OPEN");
        });

        environment.startAccountServices();

        List<JsonNode> spending = List.of(awaitFinal(alice, first), awaitFinal(alice, second));
        assertThat(spending).extracting(transfer -> transfer.get("status").asString())
                .containsExactlyInAnyOrder("COMPLETED", "REJECTED");
        assertThat(spending).filteredOn(transfer -> transfer.get("status").asString().equals("REJECTED"))
                .singleElement()
                .satisfies(transfer -> assertThat(transfer.get("rejectionReason").asString())
                        .isEqualTo("INSUFFICIENT_FUNDS"));
        JsonNode foreign = awaitFinal(alice, foreignSource);
        assertThat(foreign.get("status").asString()).isEqualTo("REJECTED");
        assertThat(foreign.get("rejectionReason").asString()).isEqualTo("SOURCE_ACCOUNT_NOT_FOUND");
        assertThat(alice.balanceOf(source)).isEqualTo("0.00");
        assertThat(bob.balanceOf(destination)).isEqualTo("150.00");
        assertThat(bob.balanceOf(bobs)).isEqualTo("50.00");
    }

    @Test
    void ca05_9_publishesFromTheOutboxAfterARestart() {
        UUID source = alice.openAccountWith("100.00");
        UUID destination = bob.openAccount();
        String destinationNumber = bob.numberOf(destination);
        environment.pauseKafka();

        UUID id = accept(alice.transfer(source, destinationNumber, "25.00", UUID.randomUUID()));
        environment.transferService().crash();
        environment.resumeKafka();
        environment.startTransferService();

        assertThat(awaitFinal(alice, id).get("status").asString()).isEqualTo("COMPLETED");
        assertThat(alice.balanceOf(source)).isEqualTo("75.00");
        assertThat(bob.balanceOf(destination)).isEqualTo("25.00");
    }

    private static UUID accept(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        return UUID.fromString(json(response).get("id").asString());
    }

    private static JsonNode awaitFinal(Customer customer, UUID id) {
        return await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(500))
                .until(() -> json(customer.getTransfer(id)),
                        transfer -> !transfer.get("status").asString().equals("PENDING"));
    }
}
