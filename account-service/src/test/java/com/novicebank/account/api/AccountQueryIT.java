package com.novicebank.account.api;

import com.novicebank.account.api.support.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AccountQueryIT extends ApiIntegrationTest {

    @Test
    void ca03_1_listsOnlyTheCustomersAccountsInOpeningOrder() {
        String alice = newCustomer();
        String bob = newCustomer();
        UUID first = openAccount(alice, "USD");
        UUID second = openAccount(alice, "EUR");
        openAccount(bob, "USD");

        JsonNode items = body(mvc.get().uri(ACCOUNTS).with(customer(alice)).exchange()).get("items");

        assertThat(items).hasSize(2);
        assertThat(items.get(0).get("id").asString()).isEqualTo(first.toString());
        assertThat(items.get(1).get("id").asString()).isEqualTo(second.toString());
    }

    @Test
    void ca03_2_returnsAnEmptyListForACustomerWithoutAccounts() {
        assertThat(mvc.get().uri(ACCOUNTS).with(customer(newCustomer())))
                .hasStatusOk()
                .bodyJson().extractingPath("$.items").asArray().isEmpty();
    }

    @Test
    void ca03_3_returnsTheBalancesOfAnOwnAccount() {
        String alice = newCustomer();
        UUID account = openAccount(alice, "USD");
        deposit(alice, account, "500.00", "USD");

        JsonNode details = getAccount(alice, account);

        assertThat(details.get("balance").asString()).isEqualTo("500.00");
        assertThat(details.get("availableBalance").asString()).isEqualTo("500.00");
        assertThat(details.get("number").asString()).hasSize(12);
        assertThat(details.has("openedAt")).isTrue();
    }

    @Test
    void ca03_4_hidesAccountsOfOtherCustomers() {
        UUID bobsAccount = openAccount(newCustomer(), "USD");

        assertThat(mvc.get().uri(ACCOUNTS + "/{id}", bobsAccount).with(customer(newCustomer())))
                .hasStatus(404)
                .bodyJson().extractingPath("$.code").isEqualTo("ACCOUNT_NOT_FOUND");
    }

    @Test
    void ca03_5_rejectsAnInvalidIdentifier() {
        assertThat(mvc.get().uri(ACCOUNTS + "/abc").with(customer(newCustomer())))
                .hasStatus(400)
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
                    assertThat(json).extractingPath("$.errors[0].field").isEqualTo("accountId");
                });
    }
}
