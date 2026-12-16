package com.novicebank.account.api;

import com.novicebank.account.api.support.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DemoDepositIT extends ApiIntegrationTest {

    @Test
    void ca02_1_movesMoneyFromFundingToTheCustomer() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");

        MvcTestResult result = deposit(alice, account, "500.00", "USD", UUID.randomUUID());

        assertThat(result).hasStatusOk().doesNotContainHeader(REPLAYED);
        JsonNode deposit = body(result);
        assertThat(deposit.get("balanceAfter").asString()).isEqualTo("500.00");
        assertThat(deposit.get("amount").asString()).isEqualTo("500.00");
        assertThat(getAccount(alice, account).get("balance").asString()).isEqualTo("500.00");
        assertThat(getAccount(alice, account).get("availableBalance").asString()).isEqualTo("500.00");

        List<Map<String, Object>> entries = jdbc.sql("""
                        SELECT coalesce(a.system_code, 'CUSTOMER') AS owner, e.direction, e.amount
                        FROM ledger_entry e JOIN account a ON a.id = e.account_id
                        WHERE e.transaction_id = :transactionId
                        ORDER BY e.direction DESC
                        """)
                .param("transactionId", UUID.fromString(deposit.get("transactionId").asString()))
                .query()
                .listOfRows();
        assertThat(entries).hasSize(2);
        assertThat(entries.get(0)).containsEntry("owner", "FUNDING_USD").containsEntry("direction", "DEBIT");
        assertThat(entries.get(1)).containsEntry("owner", "CUSTOMER").containsEntry("direction", "CREDIT");
        assertThat(entries).allSatisfy(entry ->
                assertThat((BigDecimal) entry.get("amount")).isEqualByComparingTo("500.00"));
    }

    @Test
    void ca02_2_rejectsAmountsOutOfRange() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");

        for (String amount : List.of("1000.01", "0", "-5.00", "1.001")) {
            assertThat(deposit(alice, account, amount, "USD", UUID.randomUUID()))
                    .hasStatus(400)
                    .bodyJson()
                    .satisfies(json -> {
                        assertThat(json).extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
                        assertThat(json).extractingPath("$.errors[0].field").isEqualTo("amount");
                    });
        }
    }

    @Test
    void ca02_3_rejectsAnotherCurrency() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");

        assertThat(deposit(alice, account, "100.00", "EUR", UUID.randomUUID()))
                .hasStatus(422)
                .bodyJson().extractingPath("$.code").isEqualTo("CURRENCY_MISMATCH");
        assertThat(getAccount(alice, account).get("balance").asString()).isEqualTo("0.00");
    }

    @Test
    void ca02_4_enforcesTheDailyLimitUnderConcurrency() throws Exception {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");

        List<MvcTestResult> results = concurrently(6,
                attempt -> deposit(alice, account, "100.00", "USD", UUID.randomUUID()));

        assertThat(results).filteredOn(result -> result.getResponse().getStatus() == 200).hasSize(3);
        assertThat(results).filteredOn(result -> result.getResponse().getStatus() == 422)
                .hasSize(3)
                .allSatisfy(result -> assertThat(body(result).get("code").asString())
                        .isEqualTo("DEMO_DEPOSIT_LIMIT_REACHED"));
        assertThat(getAccount(alice, account).get("balance").asString()).isEqualTo("300.00");
    }

    @Test
    void ca02_5_hidesAccountsOfOtherCustomers() {
        UUID bobsAccount = openAccount(newCustomer(), "USD");

        assertThat(deposit(newCustomer(), bobsAccount, "100.00", "USD", UUID.randomUUID()))
                .hasStatus(404)
                .bodyJson().extractingPath("$.code").isEqualTo("ACCOUNT_NOT_FOUND");
    }

    @Test
    void ca02_6_replaysTheOriginalResponseForTheSameKey() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");
        UUID key = UUID.randomUUID();
        MvcTestResult first = deposit(alice, account, "500.00", "USD", key);

        MvcTestResult replay = deposit(alice, account, "500.00", "USD", key);

        assertThat(replay).hasStatusOk().hasHeader(REPLAYED, "true");
        assertThat(body(replay)).isEqualTo(body(first));
        assertThat(getAccount(alice, account).get("balance").asString()).isEqualTo("500.00");
    }

    @Test
    void resetsTheDailyLimitOnTheNextUtcDay() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");
        for (int i = 0; i < 3; i++) {
            deposit(alice, account, "10.00", "USD");
        }
        assertThat(deposit(alice, account, "10.00", "USD", UUID.randomUUID())).hasStatus(422);

        clock.advance(Duration.ofDays(1));

        assertThat(deposit(alice, account, "10.00", "USD", UUID.randomUUID())).hasStatusOk();
    }

    @Test
    void keepsTheLedgerBalancedAcrossAllAccounts() {
        String alice = newCustomer();
        deposit(alice, openAccount(alice, "EUR"), "250.00", "EUR");

        List<Map<String, Object>> totals = jdbc.sql("""
                        SELECT currency, sum(CASE direction WHEN 'CREDIT' THEN amount ELSE -amount END) AS total
                        FROM ledger_entry GROUP BY currency
                        """)
                .query()
                .listOfRows();

        assertThat(totals).isNotEmpty().allSatisfy(row ->
                assertThat((BigDecimal) row.get("total")).isEqualByComparingTo(BigDecimal.ZERO));
    }
}
