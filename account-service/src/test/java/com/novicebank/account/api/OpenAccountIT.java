package com.novicebank.account.api;

import com.novicebank.account.api.support.ApiIntegrationTest;
import com.novicebank.account.domain.account.AccountNumber;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;

class OpenAccountIT extends ApiIntegrationTest {

    @Test
    void ca01_1_opensAnActiveAccountWithZeroBalance() {
        String alice = newCustomer();

        MvcTestResult result = openAccount(alice, "USD", UUID.randomUUID());

        assertThat(result).hasStatus(201).doesNotContainHeader(REPLAYED);
        JsonNode account = body(result);
        assertThat(account.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(account.get("currency").asString()).isEqualTo("USD");
        assertThat(account.get("balance").asString()).isEqualTo("0.00");
        assertThat(account.get("availableBalance").asString()).isEqualTo("0.00");
        assertThatNoException().isThrownBy(() -> new AccountNumber(account.get("number").asString()));
        assertThat(result.getResponse().getHeader("Location"))
                .isEqualTo(ACCOUNTS + "/" + account.get("id").asString());
    }

    @Test
    void ca01_2_rejectsAnUnsupportedCurrency() {
        String alice = newCustomer();

        assertThat(openAccount(alice, "JPY", UUID.randomUUID()))
                .hasStatus(422)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson().extractingPath("$.code").isEqualTo("UNSUPPORTED_CURRENCY");
        assertThat(accountCount(alice)).isZero();
    }

    @Test
    void ca01_3_rejectsASixthAccount() {
        String alice = newCustomer();
        for (int i = 0; i < 5; i++) {
            openAccount(alice, "USD");
        }

        assertThat(openAccount(alice, "EUR", UUID.randomUUID()))
                .hasStatus(422)
                .bodyJson().extractingPath("$.code").isEqualTo("ACCOUNT_LIMIT_REACHED");
    }

    @Test
    void ca01_4_neverExceedsTheLimitUnderConcurrency() throws Exception {
        String alice = newCustomer();
        for (int i = 0; i < 4; i++) {
            openAccount(alice, "USD");
        }

        List<Integer> statuses = concurrently(10,
                attempt -> openAccount(alice, "USD", UUID.randomUUID()).getResponse().getStatus());

        assertThat(statuses).filteredOn(status -> status == 201).hasSize(1);
        assertThat(statuses).filteredOn(status -> status == 422).hasSize(9);
        assertThat(accountCount(alice)).isEqualTo(5);
    }

    @Test
    void ca01_5_replaysTheOriginalResponseForTheSameKey() {
        String alice = newCustomer();
        UUID key = UUID.randomUUID();
        MvcTestResult first = openAccount(alice, "USD", key);

        MvcTestResult replay = openAccount(alice, "USD", key);

        assertThat(replay).hasStatus(201).hasHeader(REPLAYED, "true");
        assertThat(body(replay)).isEqualTo(body(first));
        assertThat(replay.getResponse().getHeader("Location")).isEqualTo(first.getResponse().getHeader("Location"));
        assertThat(accountCount(alice)).isEqualTo(1);
    }

    @Test
    void ca01_6_rejectsTheSameKeyWithAnotherCurrency() {
        String alice = newCustomer();
        UUID key = UUID.randomUUID();
        openAccount(alice, "USD", key);

        assertThat(openAccount(alice, "EUR", key))
                .hasStatus(422)
                .bodyJson().extractingPath("$.code").isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(accountCount(alice)).isEqualTo(1);
    }

    @Test
    void ca01_7_requiresAuthentication() {
        assertThat(mvc.post().uri(ACCOUNTS)
                .header(IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currency\":\"USD\"}"))
                .hasStatus(401);
    }

    @Test
    void createsASingleAccountWhenTheSameKeyArrivesConcurrently() throws Exception {
        String alice = newCustomer();
        UUID key = UUID.randomUUID();

        List<MvcTestResult> results = concurrently(10, attempt -> openAccount(alice, "USD", key));

        assertThat(results).allSatisfy(result -> assertThat(result).hasStatus(201));
        assertThat(results).filteredOn(result -> result.getResponse().getHeader(REPLAYED) == null).hasSize(1);
        assertThat(results).extracting(result -> body(result).get("id").asString()).containsOnly(
                body(results.getFirst()).get("id").asString());
        assertThat(accountCount(alice)).isEqualTo(1);
    }

    @Test
    void doesNotConsumeTheKeyWhenTheRequestFails() {
        String alice = newCustomer();
        UUID key = UUID.randomUUID();

        assertThat(openAccount(alice, "JPY", key)).hasStatus(422);

        assertThat(openAccount(alice, "USD", key)).hasStatus(201).doesNotContainHeader(REPLAYED);
    }

    @Test
    void validatesTheCurrencyFormat() {
        String alice = newCustomer();

        assertThat(openAccount(alice, "usd", UUID.randomUUID()))
                .hasStatus(400)
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
                    assertThat(json).extractingPath("$.errors[0].field").isEqualTo("currency");
                });
    }

    private int accountCount(String subject) {
        return body(mvc.get().uri(ACCOUNTS).with(customer(subject)).exchange()).get("items").size();
    }
}
