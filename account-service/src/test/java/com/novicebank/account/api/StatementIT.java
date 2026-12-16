package com.novicebank.account.api;

import com.novicebank.account.api.support.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class StatementIT extends ApiIntegrationTest {

    @Test
    void ca04_1_listsEntriesNewestFirstWithTheirRunningBalance() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");
        deposit(alice, account, "100.00", "USD");
        deposit(alice, account, "200.00", "USD");
        deposit(alice, account, "300.00", "USD");

        JsonNode items = body(statement(alice, account, "")).get("items");

        assertThat(items).extracting(item -> item.get("sequence").asLong()).containsExactly(3L, 2L, 1L);
        assertThat(items).extracting(item -> item.get("balanceAfter").asString())
                .containsExactly("600.00", "300.00", "100.00");
        assertThat(items).allSatisfy(item -> {
            assertThat(item.get("type").asString()).isEqualTo("DEMO_DEPOSIT");
            assertThat(item.get("direction").asString()).isEqualTo("CREDIT");
            assertThat(item.get("description").asString()).isEqualTo("Demo deposit");
            assertThat(item.has("counterpartyAccountNumber")).isFalse();
            assertThat(item.has("transferId")).isFalse();
        });
        assertThat(items.get(0).get("balanceAfter").asString())
                .isEqualTo(getAccount(alice, account).get("balance").asString());
    }

    @Test
    void ca04_2_walksEveryPageWithoutDuplicatesOrGaps() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");
        for (int i = 1; i <= 45; i++) {
            deposit(alice, account, "1.00", "USD");
            if (i % 3 == 0) {
                clock.advance(Duration.ofDays(1));
            }
        }

        List<Integer> pageSizes = new ArrayList<>();
        List<Long> sequences = new ArrayList<>();
        String cursor = null;
        do {
            JsonNode page = body(statement(alice, account, "limit=20" + (cursor == null ? "" : "&cursor=" + cursor)));
            pageSizes.add(page.get("items").size());
            page.get("items").forEach(item -> sequences.add(item.get("sequence").asLong()));
            cursor = page.has("nextCursor") ? page.get("nextCursor").asString() : null;
        } while (cursor != null);

        assertThat(pageSizes).containsExactly(20, 20, 5);
        assertThat(sequences).hasSize(45).doesNotHaveDuplicates().isSortedAccordingTo((a, b) -> Long.compare(b, a));
        assertThat(sequences.getLast()).isEqualTo(1L);
    }

    @Test
    void ca04_3_ignoresEntriesPostedWhilePaging() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");
        deposit(alice, account, "1.00", "USD");
        deposit(alice, account, "2.00", "USD");
        deposit(alice, account, "3.00", "USD");
        JsonNode firstPage = body(statement(alice, account, "limit=2"));
        clock.advance(Duration.ofDays(1));
        deposit(alice, account, "4.00", "USD");

        JsonNode secondPage = body(statement(alice, account,
                "limit=2&cursor=" + firstPage.get("nextCursor").asString()));

        assertThat(firstPage.get("items")).extracting(item -> item.get("sequence").asLong()).containsExactly(3L, 2L);
        assertThat(secondPage.get("items")).extracting(item -> item.get("sequence").asLong()).containsExactly(1L);
        assertThat(secondPage.has("nextCursor")).isFalse();
    }

    @Test
    void ca04_4_filtersByAnInclusiveDateRange() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");
        deposit(alice, account, "1.00", "USD");
        clock.advance(Duration.ofDays(1));
        Instant dayStart = clock.peek().truncatedTo(ChronoUnit.DAYS);
        deposit(alice, account, "2.00", "USD");
        deposit(alice, account, "3.00", "USD");
        clock.advance(Duration.ofDays(1));
        deposit(alice, account, "4.00", "USD");

        JsonNode items = body(statement(alice, account,
                "from=" + dayStart + "&to=" + dayStart.plus(Duration.ofDays(1)).minusMillis(1))).get("items");

        assertThat(items).extracting(item -> item.get("amount").asString()).containsExactly("3.00", "2.00");
    }

    @Test
    void ca04_5_hidesStatementsOfOtherCustomers() {
        UUID bobsAccount = openAccount(newCustomer(), "USD");

        assertThat(statement(newCustomer(), bobsAccount, ""))
                .hasStatus(404)
                .bodyJson().extractingPath("$.code").isEqualTo("ACCOUNT_NOT_FOUND");
    }

    @Test
    void ca04_6_rejectsATamperedCursor() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");

        assertThat(statement(alice, account, "cursor=not-a-cursor"))
                .hasStatus(400)
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
                    assertThat(json).extractingPath("$.errors[0].field").isEqualTo("cursor");
                });
    }

    @Test
    void rejectsInvalidLimitsAndRanges() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");

        assertThat(statement(alice, account, "limit=0")).hasStatus(400)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("limit");
        assertThat(statement(alice, account, "limit=101")).hasStatus(400)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("limit");
        assertThat(statement(alice, account, "from=2026-12-15T00:00:00Z&to=2026-12-14T00:00:00Z")).hasStatus(400)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("from");
        assertThat(statement(alice, account, "from=yesterday")).hasStatus(400)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("from");
    }

    private MvcTestResult statement(String subject, UUID accountId, String query) {
        return mvc.get().uri(ACCOUNTS + "/" + accountId + "/entries" + (query.isEmpty() ? "" : "?" + query))
                .with(customer(subject))
                .exchange();
    }
}
