package com.novicebank.account.api;

import com.novicebank.account.api.support.ApiIntegrationTest;
import com.novicebank.account.domain.account.AccountNumber;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class TransferEligibilityIT extends ApiIntegrationTest {

    private static final String CHECKS = "/api/v1/transfer-eligibility-checks";

    @Test
    void grantsATransferThatCurrentlyFits() {
        String alice = newCustomer();
        UUID source = openAccount(alice, "USD");
        deposit(alice, source, "1000.00", "USD");
        String destination = numberOf(newCustomer(), "USD");

        assertThat(check(alice, source, destination, "150.00", "USD"))
                .hasStatusOk()
                .bodyJson().isEqualTo("{\"eligible\":true}");
    }

    @Test
    void ca05_2_reportsInsufficientFundsWithoutChangingAnything() {
        String alice = newCustomer();
        UUID source = openAccount(alice, "USD");
        deposit(alice, source, "100.00", "USD");
        String destination = numberOf(newCustomer(), "USD");

        assertThat(check(alice, source, destination, "150.00", "USD"))
                .hasStatusOk()
                .bodyJson().isEqualTo("{\"eligible\":false,\"reason\":\"INSUFFICIENT_FUNDS\"}");
        assertThat(getAccount(alice, source).get("balance").asString()).isEqualTo("100.00");
    }

    @Test
    void ca05_10_treatsAnotherCustomersSourceAccountAsMissing() {
        String alice = newCustomer();
        String bob = newCustomer();
        UUID bobsAccount = openAccount(bob, "USD");
        deposit(bob, bobsAccount, "500.00", "USD");
        String destination = numberOf(alice, "USD");

        assertThat(reasonOf(check(alice, bobsAccount, destination, "10.00", "USD")))
                .isEqualTo("SOURCE_ACCOUNT_NOT_FOUND");
    }

    @Test
    void reportsADestinationThatDoesNotExist() {
        String alice = newCustomer();
        UUID source = funded(alice, "USD");
        String unknown = AccountNumber.random(new Random()).value();

        assertThat(reasonOf(check(alice, source, unknown, "10.00", "USD"))).isEqualTo("DESTINATION_ACCOUNT_NOT_FOUND");
    }

    @Test
    void ca05_14_presentsAFrozenDestinationAsMissing() {
        String alice = newCustomer();
        UUID source = funded(alice, "USD");
        String bob = newCustomer();
        UUID bobsAccount = openAccount(bob, "USD");
        jdbc.sql("UPDATE account SET status = 'FROZEN' WHERE id = :id").param("id", bobsAccount).update();

        assertThat(reasonOf(check(alice, source, getAccount(bob, bobsAccount).get("number").asString(), "10.00",
                "USD"))).isEqualTo("DESTINATION_ACCOUNT_NOT_FOUND");
    }

    @Test
    void reportsAnInactiveSourceAccount() {
        String alice = newCustomer();
        UUID source = funded(alice, "USD");
        jdbc.sql("UPDATE account SET status = 'FROZEN' WHERE id = :id").param("id", source).update();

        assertThat(reasonOf(check(alice, source, numberOf(newCustomer(), "USD"), "10.00", "USD")))
                .isEqualTo("ACCOUNT_NOT_ACTIVE");
    }

    @Test
    void rejectsATransferToTheSameAccount() {
        String alice = newCustomer();
        UUID source = funded(alice, "USD");

        assertThat(reasonOf(check(alice, source, getAccount(alice, source).get("number").asString(), "10.00", "USD")))
                .isEqualTo("SAME_ACCOUNT");
    }

    @Test
    void rejectsAccountsOrOrdersInAnotherCurrency() {
        String alice = newCustomer();
        UUID source = funded(alice, "USD");

        assertThat(reasonOf(check(alice, source, numberOf(newCustomer(), "EUR"), "10.00", "USD")))
                .isEqualTo("CURRENCY_MISMATCH");
        assertThat(reasonOf(check(alice, source, numberOf(newCustomer(), "USD"), "10.00", "EUR")))
                .isEqualTo("CURRENCY_MISMATCH");
    }

    @Test
    void ca05_12_rejectsANumberWithAnInvalidCheckDigit(CapturedOutput output) {
        String alice = newCustomer();
        UUID source = funded(alice, "USD");

        assertThat(check(alice, source, "731904628558", "10.00", "USD"))
                .hasStatus(400)
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
                    assertThat(json).extractingPath("$.errors[0].field").isEqualTo("destinationAccountNumber");
                });
        assertThat(output.getAll()).doesNotContain("731904628558");
    }

    @Test
    void validatesTheAmountFormat() {
        String alice = newCustomer();
        UUID source = funded(alice, "USD");

        assertThat(check(alice, source, numberOf(newCustomer(), "USD"), "10.001", "USD"))
                .hasStatus(400)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("amount");
    }

    @Test
    void rf07_17_grantsAnInterbankTransferCheckingOnlyTheSource() {
        String alice = newCustomer();
        UUID source = funded(alice, "USD");

        assertThat(checkWithoutDestination(alice, source, "500.00", "USD"))
                .hasStatusOk()
                .bodyJson().isEqualTo("{\"eligible\":true}");
    }

    @Test
    void rf07_17_appliesTheSourceRulesWithoutADestination() {
        String alice = newCustomer();
        UUID source = funded(alice, "USD");
        UUID frozen = funded(alice, "USD");
        jdbc.sql("UPDATE account SET status = 'FROZEN' WHERE id = :id").param("id", frozen).update();
        UUID othersAccount = funded(newCustomer(), "USD");

        assertThat(reasonOf(checkWithoutDestination(alice, source, "500.01", "USD"))).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(reasonOf(checkWithoutDestination(alice, source, "1.00", "EUR"))).isEqualTo("CURRENCY_MISMATCH");
        assertThat(reasonOf(checkWithoutDestination(alice, frozen, "1.00", "USD"))).isEqualTo("ACCOUNT_NOT_ACTIVE");
        assertThat(reasonOf(checkWithoutDestination(alice, othersAccount, "1.00", "USD")))
                .isEqualTo("SOURCE_ACCOUNT_NOT_FOUND");
    }

    @Test
    void requiresAuthentication() {
        assertThat(mvc.post().uri(CHECKS).contentType(MediaType.APPLICATION_JSON).content("{}")).hasStatus(401);
    }

    private MvcTestResult check(String subject, UUID source, String destination, String amount, String currency) {
        return mvc.post().uri(CHECKS)
                .with(customer(subject))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"%s","currency":"%s"}
                        """.formatted(source, destination, amount, currency))
                .exchange();
    }

    private MvcTestResult checkWithoutDestination(String subject, UUID source, String amount, String currency) {
        return mvc.post().uri(CHECKS)
                .with(customer(subject))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"sourceAccountId":"%s","amount":"%s","currency":"%s"}
                        """.formatted(source, amount, currency))
                .exchange();
    }

    private static String reasonOf(MvcTestResult result) {
        assertThat(result).hasStatusOk();
        JsonNode json = body(result);
        assertThat(json.get("eligible").asBoolean()).isFalse();
        return json.get("reason").asString();
    }

    private UUID funded(String subject, String currency) {
        UUID account = openAccount(subject, currency);
        deposit(subject, account, "500.00", currency);
        return account;
    }

    private String numberOf(String subject, String currency) {
        return getAccount(subject, openAccount(subject, currency)).get("number").asString();
    }
}
