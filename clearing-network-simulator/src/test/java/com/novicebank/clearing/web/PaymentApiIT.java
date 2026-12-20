package com.novicebank.clearing.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "novicebank.simulator.lost-response-delay=300ms",
        "management.tracing.export.otlp.enabled=false",
        "management.logging.export.otlp.enabled=false"
})
@AutoConfigureMockMvc
class PaymentApiIT {

    private static final String PAYMENTS = "/payments";
    private static final Duration LOST_RESPONSE_DELAY = Duration.ofMillis(300);

    @Autowired
    private MockMvcTester mvc;

    @AfterEach
    void endOutage() {
        changeOutage(false);
    }

    @Test
    void acceptsAPaymentAndReportsItsStatus() {
        UUID reference = UUID.randomUUID();

        MvcTestResult submitted = submit(reference, "ACMEBK01", "40021937", "250.00");

        assertThat(submitted).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.reference", value -> value.assertThat().isEqualTo(reference.toString()))
                .hasPathSatisfying("$.status", value -> value.assertThat().isEqualTo("ACCEPTED"))
                .hasPathSatisfying("$.processedAt", value -> value.assertThat().isNotNull())
                .doesNotHavePath("$.reason");
        assertThat(find(reference)).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("ACCEPTED");
    }

    @Test
    void returnsTheOriginalResultForARepeatedPayment() {
        UUID reference = UUID.randomUUID();
        submit(reference, "ACMEBK01", "40021937", "250.00");

        assertThat(submit(reference, "ACMEBK01", "40021937", "250.00")).hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("ACCEPTED");
        assertThat(inspect(reference)).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.deliveries", value -> value.assertThat().isEqualTo(2))
                .hasPathSatisfying("$.status", value -> value.assertThat().isEqualTo("ACCEPTED"));
    }

    @Test
    void refusesAReusedReferenceWithDifferentContent() {
        UUID reference = UUID.randomUUID();
        submit(reference, "ACMEBK01", "40021937", "250.00");

        assertThat(submit(reference, "ACMEBK01", "40021937", "999.00")).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("REFERENCE_CONFLICT");
    }

    @Test
    void rejectsAccountsEndingIn9001AndUnknownBanks() {
        assertThat(submit(UUID.randomUUID(), "ACMEBK01", "40029001", "250.00")).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.status", value -> value.assertThat().isEqualTo("REJECTED"))
                .hasPathSatisfying("$.reason", value -> value.assertThat().isEqualTo("ACCOUNT_NOT_FOUND"));
        assertThat(submit(UUID.randomUUID(), "ZZZZZZ99", "40021937", "250.00")).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.status", value -> value.assertThat().isEqualTo("REJECTED"))
                .hasPathSatisfying("$.reason", value -> value.assertThat().isEqualTo("UNKNOWN_BANK"));
    }

    @Test
    void answersLateForAccountsEndingIn9002ButKeepsThePayment() {
        UUID reference = UUID.randomUUID();
        long start = System.nanoTime();

        MvcTestResult submitted = submit(reference, "ACMEBK01", "40029002", "250.00");

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(LOST_RESPONSE_DELAY);
        assertThat(submitted).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("ACCEPTED");
        assertThat(find(reference)).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("ACCEPTED");
    }

    @Test
    void dropsTheFirstDeliveryForAccountsEndingIn9003() {
        UUID reference = UUID.randomUUID();

        assertThat(submit(reference, "ACMEBK01", "40029003", "250.00")).hasStatus(HttpStatus.GATEWAY_TIMEOUT)
                .bodyJson().extractingPath("$.code").isEqualTo("RESPONSE_LOST");
        assertThat(find(reference)).hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("PAYMENT_NOT_FOUND");
        assertThat(submit(reference, "ACMEBK01", "40029003", "250.00")).hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("ACCEPTED");
    }

    @Test
    void answers202ProcessingForAccountsEndingIn9004UntilAnAdministratorSettlesIt() {
        UUID reference = UUID.randomUUID();

        assertThat(submit(reference, "ACMEBK01", "40029004", "250.00")).hasStatus(HttpStatus.ACCEPTED).bodyJson()
                .hasPathSatisfying("$.status", value -> value.assertThat().isEqualTo("PROCESSING"))
                .doesNotHavePath("$.processedAt");
        assertThat(find(reference)).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("PROCESSING");

        assertThat(settle(reference, "{\"status\":\"REJECTED\",\"reason\":\"ACCOUNT_NOT_FOUND\"}")).hasStatusOk();
        assertThat(find(reference)).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.status", value -> value.assertThat().isEqualTo("REJECTED"))
                .hasPathSatisfying("$.reason", value -> value.assertThat().isEqualTo("ACCOUNT_NOT_FOUND"));
        assertThat(settle(reference, "{\"status\":\"ACCEPTED\"}")).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("PAYMENT_ALREADY_SETTLED");
    }

    @Test
    void validatesTheSettlement() {
        UUID reference = UUID.randomUUID();
        submit(reference, "ACMEBK01", "40029004", "250.00");

        assertThat(settle(reference, "{\"status\":\"REJECTED\"}")).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("reason");
        assertThat(settle(UUID.randomUUID(), "{\"status\":\"ACCEPTED\"}")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void answers503WithoutProcessingForAccountsEndingIn9005() {
        UUID reference = UUID.randomUUID();

        assertThat(submit(reference, "ACMEBK01", "40029005", "250.00")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.code").isEqualTo("NETWORK_UNAVAILABLE");
        assertThat(find(reference)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void refusesEveryCallDuringAnOutageAndRecoversAfterIt() {
        UUID reference = UUID.randomUUID();
        submit(reference, "ACMEBK01", "40021937", "250.00");

        assertThat(changeOutage(true)).hasStatusOk().bodyJson().extractingPath("$.active").isEqualTo(true);
        assertThat(mvc.get().uri("/admin/outage")).hasStatusOk().bodyJson().extractingPath("$.active").isEqualTo(true);
        assertThat(submit(UUID.randomUUID(), "ACMEBK01", "40021937", "250.00"))
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(find(reference)).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);

        changeOutage(false);
        assertThat(find(reference)).hasStatusOk();
    }

    @Test
    void validatesThePayment() {
        String body = """
                {"reference":"not-a-uuid","originBankCode":"NOVBNK01","beneficiaryBankCode":"acme",
                 "beneficiaryAccountNumber":"123","amount":"0.00","currency":"usd"}""";

        assertThat(mvc.post().uri(PAYMENTS).contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.code").isEqualTo("MALFORMED_REQUEST");

        assertThat(submit(UUID.randomUUID(), "acme", "123", "0.00")).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
                .hasPathSatisfying("$.code", value -> value.assertThat().isEqualTo("VALIDATION_FAILED"))
                .hasPathSatisfying("$.errors", value -> value.assertThat().asArray().hasSize(3));
        assertThat(find("not-a-uuid")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void reportsUnknownReferences() {
        assertThat(find(UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(inspect(UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void exposesLivenessAndReadinessProbes() {
        assertThat(mvc.get().uri("/actuator/health/liveness")).hasStatusOk();
        assertThat(mvc.get().uri("/actuator/health/readiness")).hasStatusOk();
    }

    private MvcTestResult submit(UUID reference, String beneficiaryBankCode, String accountNumber, String amount) {
        String body = """
                {"reference":"%s","originBankCode":"NOVBNK01","beneficiaryBankCode":"%s",
                 "beneficiaryAccountNumber":"%s","amount":"%s","currency":"USD"}"""
                .formatted(reference, beneficiaryBankCode, accountNumber, amount);
        return mvc.post().uri(PAYMENTS).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private MvcTestResult find(Object reference) {
        return mvc.get().uri(PAYMENTS + "/" + reference).exchange();
    }

    private MvcTestResult inspect(UUID reference) {
        return mvc.get().uri("/admin/payments/" + reference).exchange();
    }

    private MvcTestResult settle(UUID reference, String body) {
        return mvc.put().uri("/admin/payments/" + reference + "/settlement")
                .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private MvcTestResult changeOutage(boolean active) {
        return mvc.put().uri("/admin/outage").contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":" + active + "}").exchange();
    }
}
