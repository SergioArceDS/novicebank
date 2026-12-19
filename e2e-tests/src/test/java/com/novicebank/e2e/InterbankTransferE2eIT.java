package com.novicebank.e2e;

import com.novicebank.e2e.support.CircuitBreakers;
import com.novicebank.e2e.support.Database;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.novicebank.e2e.support.Customer.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class InterbankTransferE2eIT extends InterbankE2eTest {

    private static final Duration CIRCUIT_OPENING_TIMEOUT = Duration.ofSeconds(30);

    @Test
    void ca07_1_completesAPaymentTheNetworkAccepts() {
        UUID source = alice.openAccountWith("1000.00");
        String beneficiary = externalAccount(ACCEPTED_SUFFIX);

        HttpResponse<String> response = alice.interbankTransfer(source, BANK, beneficiary, "250.00", UUID.randomUUID());

        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        JsonNode accepted = json(response);
        UUID id = UUID.fromString(accepted.get("id").asString());
        assertThat(accepted.get("type").asString()).isEqualTo("INTERBANK");
        assertThat(accepted.get("status").asString()).isEqualTo("PENDING");
        assertThat(accepted.get("destinationBankCode").asString()).isEqualTo(BANK);
        assertThat(accepted.get("destinationAccountNumber").asString()).isEqualTo(masked(beneficiary));

        awaitStatus(alice, id, "COMPLETED");
        assertThat(alice.balanceOf(source)).isEqualTo("750.00");
        assertThat(alice.availableBalanceOf(source)).isEqualTo("750.00");
        assertThat(clearingEntriesOf(id)).containsExactly("CREDIT|250.00");
        JsonNode payment = networkPayment(id);
        assertThat(payment.get("status").asString()).isEqualTo("ACCEPTED");
        assertThat(payment.get("deliveries").asInt()).isEqualTo(1);
    }

    @Test
    void ca07_3_releasesTheFundsWhenTheNetworkRejects() {
        UUID source = alice.openAccountWith("1000.00");

        UUID id = accept(alice.interbankTransfer(source, BANK, externalAccount("9001"), "250.00", UUID.randomUUID()));

        JsonNode rejected = awaitStatus(alice, id, "REJECTED");
        assertThat(rejected.get("rejectionReason").asString()).isEqualTo("BENEFICIARY_ACCOUNT_NOT_FOUND");
        assertThat(alice.balanceOf(source)).isEqualTo("1000.00");
        assertThat(alice.availableBalanceOf(source)).isEqualTo("1000.00");
        assertThat(alice.entries(source)).noneMatch(entry -> entry.has("transferId")
                && entry.get("transferId").asString().equals(id.toString()));
        assertThat(accounts().rows("SELECT count(*) FROM ledger_transaction WHERE transfer_id = '" + id + "'"))
                .containsExactly("0");
        assertThat(networkPayment(id).get("status").asString()).isEqualTo("REJECTED");
    }

    @Test
    void ca07_6_keepsTheFundsReservedWhileTheNetworkIsDownAndSendsWhenItReturns() {
        UUID source = alice.openAccountWith("1000.00");
        environment.clearingNetworkAdmin().setOutage(true);

        List<UUID> transfers = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            transfers.add(accept(alice.interbankTransfer(source, BANK, externalAccount(ACCEPTED_SUFFIX), "10.00",
                    UUID.randomUUID())));
        }

        transfers.forEach(id -> awaitStatus(alice, id, "FUNDS_RESERVED"));
        await().atMost(CIRCUIT_OPENING_TIMEOUT).until(() -> environment.transferCircuitBreakers()
                .state(CircuitBreakers.CLEARING_NETWORK).equals("OPEN"));
        assertThat(transfers).allSatisfy(id -> assertThat(statusOf(alice, id)).isEqualTo("FUNDS_RESERVED"));
        assertThat(alice.balanceOf(source)).isEqualTo("1000.00");
        assertThat(alice.availableBalanceOf(source)).isEqualTo("950.00");

        environment.clearingNetworkAdmin().setOutage(false);

        transfers.forEach(id -> awaitStatus(alice, id, "COMPLETED"));
        assertThat(transfers).allSatisfy(id -> assertThat(networkPayment(id).get("deliveries").asInt()).isEqualTo(1));
        assertThat(alice.balanceOf(source)).isEqualTo("950.00");
        assertThat(alice.availableBalanceOf(source)).isEqualTo("950.00");
    }

    @Test
    void ca07_7_sendsThePaymentOnceAfterTransferServiceRestarts() {
        UUID source = alice.openAccountWith("1000.00");
        environment.clearingNetworkAdmin().setOutage(true);
        UUID id = accept(alice.interbankTransfer(source, BANK, externalAccount(ACCEPTED_SUFFIX), "250.00",
                UUID.randomUUID()));
        awaitStatus(alice, id, "FUNDS_RESERVED");

        environment.transferService().crash();
        environment.clearingNetworkAdmin().setOutage(false);
        environment.startTransferService();

        awaitStatus(alice, id, "COMPLETED");
        assertThat(networkPayment(id).get("deliveries").asInt()).isEqualTo(1);
        assertThat(alice.balanceOf(source)).isEqualTo("750.00");
    }

    private static List<String> clearingEntriesOf(UUID transferId) {
        return accounts().rows("""
                SELECT e.direction, e.amount::numeric(19, 2)
                FROM ledger_entry e
                JOIN ledger_transaction t ON t.id = e.transaction_id
                JOIN account a ON a.id = e.account_id
                WHERE t.transfer_id = '%s' AND a.system_code = 'CLEARING_USD'
                """.formatted(transferId));
    }

    private static Database accounts() {
        return environment.accountDatabase();
    }
}
