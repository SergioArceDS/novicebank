package com.novicebank.e2e;

import com.novicebank.e2e.support.Customer;
import com.novicebank.e2e.support.E2eTest;
import com.novicebank.e2e.support.ServiceLogs;
import org.junit.jupiter.api.AfterEach;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.novicebank.e2e.support.Customer.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

abstract class InterbankE2eTest extends E2eTest {

    static final String BANK = "ACMEBK01";
    static final String ACCEPTED_SUFFIX = "1937";

    private static final Set<String> FINAL_STATUSES = Set.of("COMPLETED", "REJECTED", "MANUAL_REVIEW");

    @AfterEach
    void restoreTheNetwork() {
        environment.startTransferService();
        environment.restoreClearingNetwork();
    }

    static String externalAccount(String suffix) {
        return "4002" + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000)) + suffix;
    }

    static String masked(String accountNumber) {
        return "*".repeat(accountNumber.length() - 4) + accountNumber.substring(accountNumber.length() - 4);
    }

    static UUID accept(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        return UUID.fromString(json(response).get("id").asString());
    }

    static String statusOf(Customer customer, UUID transferId) {
        return json(customer.getTransfer(transferId)).get("status").asString();
    }

    static JsonNode awaitStatus(Customer customer, UUID transferId, String status) {
        Set<String> stopAt = FINAL_STATUSES.contains(status) ? FINAL_STATUSES : Set.of(status);
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(200))
                .until(() -> stopAt.contains(statusOf(customer, transferId)));
        JsonNode transfer = json(customer.getTransfer(transferId));
        assertThat(transfer.get("status").asString()).as(transfer.toString()).isEqualTo(status);
        return transfer;
    }

    static JsonNode networkPayment(UUID transferId) {
        return environment.clearingNetworkAdmin().payment(transferId).orElseThrow(
                () -> new AssertionError("The network has no payment for transfer " + transferId));
    }

    static void awaitLog(String message) {
        await().atMost(TIMEOUT).until(() -> ServiceLogs.lines(environment.transferService()).stream()
                .anyMatch(line -> line.contains(message)));
    }
}
