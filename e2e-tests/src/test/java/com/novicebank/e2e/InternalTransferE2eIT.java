package com.novicebank.e2e;

import com.novicebank.e2e.support.Customer;
import com.novicebank.e2e.support.E2eTest;
import com.novicebank.e2e.support.ServiceLogs;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.novicebank.e2e.support.Customer.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class InternalTransferE2eIT extends E2eTest {

    private static final int MAX_REQUESTS_IN_FLIGHT = 100;

    @Test
    void ca05_1_movesMoneyBetweenCustomersInASingleTrace() {
        UUID source = alice.openAccountWith("1000.00");
        UUID destination = bob.openAccount();
        String destinationNumber = bob.numberOf(destination);

        HttpResponse<String> accepted = alice.transfer(source, destinationNumber, "150.00", UUID.randomUUID());

        assertThat(accepted.statusCode()).isEqualTo(202);
        JsonNode transfer = json(accepted);
        UUID id = UUID.fromString(transfer.get("id").asString());
        String location = accepted.headers().firstValue("Location").orElseThrow();
        assertThat(location).isEqualTo("/api/v1/transfers/" + id);
        assertThat(transfer.get("status").asString()).isEqualTo("PENDING");
        assertThat(transfer.get("destinationAccountNumber").asString()).isEqualTo(masked(destinationNumber));

        await().atMost(Duration.ofSeconds(2)).pollInterval(Duration.ofMillis(100))
                .until(() -> json(alice.getLocation(location)).get("status").asString().equals("COMPLETED"));
        assertThat(alice.balanceOf(source)).isEqualTo("850.00");
        assertThat(bob.balanceOf(destination)).isEqualTo("150.00");

        JsonNode debit = entryOf(alice.entries(source), id);
        JsonNode credit = entryOf(bob.entries(destination), id);
        assertThat(debit.get("type").asString()).isEqualTo("TRANSFER_OUT");
        assertThat(credit.get("type").asString()).isEqualTo("TRANSFER_IN");
        assertThat(signed(debit).add(signed(credit))).isZero();
        assertThat(credit.get("counterpartyAccountNumber").asString()).isEqualTo(masked(alice.numberOf(source)));

        String trace = ServiceLogs.traceIdOf(environment.transferService(), "Transfer " + id + " accepted as PENDING")
                .orElseThrow();
        assertThat(ServiceLogs.traceIdOf(environment.accountServices(), "Internal transfer " + id + " posted"))
                .contains(trace);
        await().atMost(TIMEOUT).until(() -> ServiceLogs.traceIdOf(environment.transferService(),
                "Transfer " + id + " is now COMPLETED").isPresent());
        assertThat(ServiceLogs.traceIdOf(environment.transferService(), "Transfer " + id + " is now COMPLETED"))
                .contains(trace);
    }

    @Test
    void ca06_1_ca06_6_onlyTheInitiatorSeesTheTransfer() {
        UUID source = alice.openAccountWith("100.00");
        UUID destination = bob.openAccount();
        UUID id = accept(alice.transfer(source, bob.numberOf(destination), "40.00", UUID.randomUUID()));
        awaitStatus(alice, id, "COMPLETED");

        JsonNode transfer = json(alice.getTransfer(id));
        assertThat(transfer.get("completedAt")).isNotNull();
        assertThat(alice.transfers("").stream().map(item -> item.get("id").asString())).contains(id.toString());

        HttpResponse<String> foreign = bob.getTransfer(id);
        assertThat(foreign.statusCode()).isEqualTo(404);
        assertThat(json(foreign).get("code").asString()).isEqualTo("TRANSFER_NOT_FOUND");
        assertThat(bob.transfers("").stream().map(item -> item.get("id").asString())).doesNotContain(id.toString());
        assertThat(bob.entries(destination).getFirst().get("type").asString()).isEqualTo("TRANSFER_IN");
    }

    @Test
    void ca05_2_ca05_10_rejectsAtThePreCheckWithoutCreatingTransfers() {
        UUID source = alice.openAccountWith("100.00");
        UUID bobs = bob.openAccountWith("100.00");
        String destination = bob.numberOf(bob.openAccount());
        int before = alice.transfers("").size();

        assertRejected(alice.transfer(source, destination, "150.00", UUID.randomUUID()), 422, "INSUFFICIENT_FUNDS");
        assertRejected(alice.transfer(bobs, destination, "10.00", UUID.randomUUID()), 422,
                "SOURCE_ACCOUNT_NOT_FOUND");
        assertRejected(alice.transfer(source, unusedAccountNumber(), "10.00", UUID.randomUUID()), 422,
                "DESTINATION_ACCOUNT_NOT_FOUND");
        assertRejected(alice.transfer(source, "731904628558", "10.00", UUID.randomUUID()), 400, "VALIDATION_FAILED");

        assertThat(alice.transfers("")).hasSize(before);
        assertThat(alice.balanceOf(source)).isEqualTo("100.00");
        assertThat(bob.balanceOf(bobs)).isEqualTo("100.00");
    }

    @Test
    void ca05_4_neverOverdrawsWithConcurrentTransfersAndLimitedFunds() throws Exception {
        UUID source = alice.openAccountWith("1000.00");
        String destination = bob.numberOf(bob.openAccount());

        List<HttpResponse<String>> responses = concurrently(20,
                ignored -> alice.transfer(source, destination, "100.00", UUID.randomUUID()));

        List<UUID> accepted = new ArrayList<>();
        int preCheckRejections = 0;
        for (HttpResponse<String> response : responses) {
            if (response.statusCode() == 202) {
                accepted.add(UUID.fromString(json(response).get("id").asString()));
            } else {
                assertRejected(response, 422, "INSUFFICIENT_FUNDS");
                preCheckRejections++;
            }
        }
        Map<String, List<JsonNode>> finalStates = awaitFinal(alice, accepted);
        List<JsonNode> completed = finalStates.getOrDefault("COMPLETED", List.of());
        List<JsonNode> rejected = finalStates.getOrDefault("REJECTED", List.of());

        assertThat(completed).hasSize(10);
        assertThat(rejected).hasSize(10 - preCheckRejections)
                .allSatisfy(transfer -> assertThat(transfer.get("rejectionReason").asString())
                        .isEqualTo("INSUFFICIENT_FUNDS"));
        assertThat(alice.balanceOf(source)).isEqualTo("0.00");
    }

    @Test
    void ca05_5_completesOneThousandCrossedTransfersWithoutDeadlocks() throws Exception {
        UUID alices = alice.openAccountWith("1000.00");
        UUID bobs = bob.openAccountWith("1000.00");
        String alicesNumber = alice.numberOf(alices);
        String bobsNumber = bob.numberOf(bobs);

        List<HttpResponse<String>> responses = concurrently(1000, index -> index % 2 == 0
                ? alice.transfer(alices, bobsNumber, "1.00", UUID.randomUUID())
                : bob.transfer(bobs, alicesNumber, "1.00", UUID.randomUUID()));

        assertThat(responses).allSatisfy(response -> assertThat(response.statusCode()).isEqualTo(202));
        await().atMost(TIMEOUT).pollInterval(Duration.ofSeconds(1)).until(() ->
                alice.transfers("status=PENDING").isEmpty() && bob.transfers("status=PENDING").isEmpty());
        assertThat(completedFrom(alice, alices)).isEqualTo(500);
        assertThat(completedFrom(bob, bobs)).isEqualTo(500);
        assertThat(alice.balanceOf(alices)).isEqualTo("1000.00");
        assertThat(bob.balanceOf(bobs)).isEqualTo("1000.00");
        assertThat(alice.entries(alices)).hasSize(1 + 1000);
        assertThat(bob.entries(bobs)).hasSize(1 + 1000);
    }

    @Test
    void ca05_6_fiftySimultaneousRetriesCreateASingleTransfer() throws Exception {
        UUID source = alice.openAccountWith("100.00");
        UUID destination = bob.openAccount();
        String destinationNumber = bob.numberOf(destination);
        UUID key = UUID.randomUUID();
        int before = alice.transfers("").size();

        List<HttpResponse<String>> responses = concurrently(50,
                ignored -> alice.transfer(source, destinationNumber, "10.00", key));

        List<HttpResponse<String>> accepted = responses.stream().filter(response -> response.statusCode() == 202)
                .toList();
        assertThat(responses).allSatisfy(response -> assertThat(response.statusCode()).isIn(202, 409));
        assertThat(accepted).isNotEmpty();
        assertThat(accepted.stream().map(response -> json(response).get("id").asString()).distinct()).hasSize(1);
        assertThat(accepted.stream().filter(response -> response.headers().firstValue("Idempotent-Replayed").isEmpty()))
                .hasSize(1);
        UUID id = UUID.fromString(json(accepted.getFirst()).get("id").asString());
        awaitStatus(alice, id, "COMPLETED");
        assertThat(alice.transfers("")).hasSize(before + 1);
        assertThat(alice.balanceOf(source)).isEqualTo("90.00");
        assertThat(bob.balanceOf(destination)).isEqualTo("10.00");
    }

    private static List<HttpResponse<String>> concurrently(int requests,
                                                           Function<Integer, HttpResponse<String>> request)
            throws Exception {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Semaphore inFlight = new Semaphore(MAX_REQUESTS_IN_FLIGHT);
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (int index = 0; index < requests; index++) {
                int current = index;
                futures.add(executor.submit(() -> {
                    inFlight.acquire();
                    try {
                        return request.apply(current);
                    } finally {
                        inFlight.release();
                    }
                }));
            }
            List<HttpResponse<String>> responses = new ArrayList<>();
            for (Future<HttpResponse<String>> future : futures) {
                responses.add(future.get());
            }
            return responses;
        }
    }

    private static Map<String, List<JsonNode>> awaitFinal(Customer customer, List<UUID> transfers) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(500)).until(() -> transfers.stream()
                .noneMatch(id -> json(customer.getTransfer(id)).get("status").asString().equals("PENDING")));
        return transfers.stream()
                .map(id -> json(customer.getTransfer(id)))
                .collect(Collectors.groupingBy(transfer -> transfer.get("status").asString()));
    }

    private static long completedFrom(Customer customer, UUID account) {
        return customer.transfers("status=COMPLETED").stream()
                .filter(transfer -> transfer.get("sourceAccountId").asString().equals(account.toString()))
                .count();
    }

    private static UUID accept(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        return UUID.fromString(json(response).get("id").asString());
    }

    private static void awaitStatus(Customer customer, UUID id, String status) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(200))
                .until(() -> json(customer.getTransfer(id)).get("status").asString().equals(status));
    }

    private static void assertRejected(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(json(response).get("code").asString()).isEqualTo(code);
    }

    private static JsonNode entryOf(List<JsonNode> entries, UUID transferId) {
        return entries.stream()
                .filter(entry -> entry.has("transferId") && entry.get("transferId").asString().equals(transferId.toString()))
                .findFirst()
                .orElseThrow();
    }

    private static BigDecimal signed(JsonNode entry) {
        BigDecimal amount = new BigDecimal(entry.get("amount").asString());
        return entry.get("direction").asString().equals("DEBIT") ? amount.negate() : amount;
    }

    static String masked(String number) {
        return "********" + number.substring(number.length() - 4);
    }

    static String unusedAccountNumber() {
        String body = "9" + String.format("%010d", Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 10_000_000_000L));
        int sum = 0;
        for (int index = 0; index < body.length(); index++) {
            int digit = body.charAt(body.length() - 1 - index) - '0';
            if (index % 2 == 0) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
        }
        return body + (10 - sum % 10) % 10;
    }
}
