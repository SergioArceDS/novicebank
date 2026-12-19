package com.novicebank.e2e;

import com.novicebank.e2e.support.Database;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class UnreliableNetworkE2eIT extends InterbankE2eTest {

    private static final int TRANSFERS = 200;
    private static final String INITIAL_BALANCE = "1000.00";
    private static final Duration SETTLEMENT_TIMEOUT = Duration.ofMinutes(4);

    @Test
    void ca07_11_conservesMoneyWhileTheNetworkFailsDelaysAndLosesAnswersAtRandom() {
        environment.useUnreliableClearingNetwork();
        UUID source = alice.openAccountWith(INITIAL_BALANCE);

        Map<UUID, BigDecimal> amounts = new LinkedHashMap<>();
        for (int index = 0; index < TRANSFERS; index++) {
            BigDecimal amount = BigDecimal.valueOf(100 + index % 300, 2);
            UUID id = accept(alice.interbankTransfer(source, BANK, externalAccount(ACCEPTED_SUFFIX),
                    amount.toPlainString(), UUID.randomUUID()));
            amounts.put(id, amount);
        }
        String ids = amounts.keySet().stream().map(id -> "'" + id + "'").collect(Collectors.joining(","));

        await().atMost(SETTLEMENT_TIMEOUT).pollInterval(Duration.ofSeconds(2)).until(() -> transfers().value(
                "SELECT count(*) FROM transfer WHERE id IN (" + ids + ") AND status NOT IN "
                        + "('COMPLETED', 'REJECTED', 'MANUAL_REVIEW')").equals("0"));
        assertThat(transfers().rows("SELECT status, count(*) FROM transfer WHERE id IN (" + ids + ") GROUP BY status"))
                .containsExactly("COMPLETED|" + TRANSFERS);

        assertThat(sumOfEntriesByCurrency()).as("currencies whose entries do not add up to zero")
                .allSatisfy((currency, sum) -> assertThat(sum).isZero());
        assertThat(accounts().value("SELECT count(*) FROM account WHERE balance - held_balance < 0 AND type = 'CUSTOMER'"))
                .isEqualTo("0");
        assertThat(holdStatuses(ids)).hasSize(TRANSFERS).containsOnlyKeys(amounts.keySet())
                .allSatisfy((id, status) -> assertThat(status).as("hold of %s", id).isEqualTo("CAPTURED"));
        assertThat(amounts.keySet()).allSatisfy(id ->
                assertThat(networkPayment(id).get("status").asString()).as("payment of %s", id).isEqualTo("ACCEPTED"));
        String expectedBalance = new BigDecimal(INITIAL_BALANCE)
                .subtract(amounts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)).toPlainString();
        assertThat(alice.balanceOf(source)).isEqualTo(expectedBalance);
        assertThat(alice.availableBalanceOf(source)).isEqualTo(expectedBalance);
    }

    private static Map<String, BigDecimal> sumOfEntriesByCurrency() {
        return accounts().rows("""
                        SELECT currency, sum(CASE WHEN direction = 'CREDIT' THEN amount ELSE -amount END)
                        FROM ledger_entry GROUP BY currency
                        """).stream()
                .map(row -> row.split("\\|"))
                .collect(Collectors.toMap(columns -> columns[0], columns -> new BigDecimal(columns[1])));
    }

    private static Map<UUID, String> holdStatuses(String ids) {
        return accounts().rows("SELECT transfer_id, status FROM fund_hold WHERE transfer_id IN (" + ids + ")").stream()
                .map(row -> row.split("\\|"))
                .collect(Collectors.toMap(columns -> UUID.fromString(columns[0]), columns -> columns[1]));
    }

    private static Database accounts() {
        return environment.accountDatabase();
    }

    private static Database transfers() {
        return environment.transferDatabase();
    }
}
