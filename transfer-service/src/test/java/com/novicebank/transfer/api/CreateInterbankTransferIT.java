package com.novicebank.transfer.api;

import com.novicebank.transfer.api.support.ApiIntegrationTest;
import com.novicebank.transfer.api.support.MessageContracts;
import com.novicebank.transfer.api.support.TestInfrastructure;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class CreateInterbankTransferIT extends ApiIntegrationTest {

    @Test
    void rf07_1_acceptsAnInterbankTransferAsPendingWithItsLocation() {
        String alice = newCustomer();
        UUID source = UUID.randomUUID();

        MvcTestResult result = createTransfer(alice,
                interbankBody(source, BANK_CODE, EXTERNAL_DESTINATION, "250.00", "Rent"), UUID.randomUUID());

        assertThat(result).hasStatus(202);
        JsonNode transfer = body(result);
        UUID id = UUID.fromString(transfer.get("id").asString());
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/v1/transfers/" + id);
        assertThat(transfer.get("type").asString()).isEqualTo("INTERBANK");
        assertThat(transfer.get("status").asString()).isEqualTo("PENDING");
        assertThat(transfer.get("sourceAccountId").asString()).isEqualTo(source.toString());
        assertThat(transfer.get("destinationBankCode").asString()).isEqualTo(BANK_CODE);
        assertThat(transfer.get("destinationAccountNumber").asString()).isEqualTo(MASKED_EXTERNAL_DESTINATION);
        assertThat(transfer.get("amount").asString()).isEqualTo("250.00");
        assertThat(transfer.get("description").asString()).isEqualTo("Rent");
        assertThat(result).bodyText().doesNotContain(EXTERNAL_DESTINATION);
        assertThat(statusOf(id)).isEqualTo("PENDING");
    }

    @Test
    void storesTheFullNumberOnlyInThePaymentInstruction() {
        UUID id = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "250.00");

        Map<String, Object> transfer = jdbc.sql("""
                        SELECT destination_bank_code, destination_account_number_masked FROM transfer WHERE id = :id
                        """)
                .param("id", id).query().singleRow();
        assertThat(transfer.get("destination_bank_code")).isEqualTo(BANK_CODE);
        assertThat(transfer.get("destination_account_number_masked")).isEqualTo(MASKED_EXTERNAL_DESTINATION);
        assertThat(jdbc.sql("SELECT beneficiary_account_number FROM payment_instruction WHERE transfer_id = :id")
                .param("id", id).query(String.class).single()).isEqualTo(EXTERNAL_DESTINATION);
    }

    @Test
    void rf07_5_asksAccountServiceOnlyAboutTheSourceAccount() {
        UUID source = UUID.randomUUID();

        createInterbankTransfer(newCustomer(), source, "250.00");

        assertThat(accountService.requests()).singleElement().satisfies(request -> {
            assertThat(request.path()).isEqualTo("/api/v1/transfer-eligibility-checks");
            assertThat(request.authorization()).isEqualTo("Bearer token");
            JsonNode body = json(request.body());
            assertThat(body.get("sourceAccountId").asString()).isEqualTo(source.toString());
            assertThat(body.hasNonNull("destinationAccountNumber")).isFalse();
            assertThat(body.get("amount").asString()).isEqualTo("250.00");
            assertThat(body.get("currency").asString()).isEqualTo("USD");
            assertThat(request.body()).doesNotContain(EXTERNAL_DESTINATION);
        });
    }

    @Test
    void rf07_1_publishesReserveFundsWithoutTheExternalNumber() {
        Consumer<String, String> commands = subscribedTo(TestInfrastructure.LEDGER_COMMANDS);
        try (commands) {
            String alice = newCustomer();
            UUID source = UUID.randomUUID();
            UUID id = createInterbankTransfer(alice, source, "250.00");

            ConsumerRecord<String, String> record = awaitRecord(commands, id.toString());
            MessageContracts.assertConforms(record.value());

            JsonNode envelope = json(record.value());
            assertThat(envelope.get("type").asString()).isEqualTo("ReserveFunds");
            JsonNode payload = envelope.get("payload");
            assertThat(payload.get("transferId").asString()).isEqualTo(id.toString());
            assertThat(payload.get("initiatorId").asString()).isEqualTo(alice);
            assertThat(payload.get("sourceAccountId").asString()).isEqualTo(source.toString());
            assertThat(payload.get("amount").asString()).isEqualTo("250.00");
            assertThat(payload.get("currency").asString()).isEqualTo("USD");
            assertThat(record.value()).doesNotContain(EXTERNAL_DESTINATION).doesNotContain(BANK_CODE);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"INSUFFICIENT_FUNDS", "SOURCE_ACCOUNT_NOT_FOUND", "CURRENCY_MISMATCH",
            "ACCOUNT_NOT_ACTIVE"})
    void rf07_5_answers422WithTheReasonOfThePreCheckAndCreatesNothing(String reason) {
        String alice = newCustomer();
        accountService.respondRejected(reason);

        assertThat(createTransfer(alice, interbankBody(UUID.randomUUID(), BANK_CODE, EXTERNAL_DESTINATION, "250.00",
                null), UUID.randomUUID()))
                .hasStatus(422)
                .bodyJson().extractingPath("$.code").isEqualTo(reason);
        assertThat(transfersOf(alice)).isZero();
    }

    @Test
    void rf07_5_acceptsTheTransferAsPendingWhenThePreCheckIsUnavailable() {
        accountService.respondWithStatus(503);

        assertThat(createTransfer(newCustomer(), interbankBody(UUID.randomUUID(), BANK_CODE, EXTERNAL_DESTINATION,
                "250.00", null), UUID.randomUUID()))
                .hasStatus(202)
                .bodyJson().extractingPath("$.status").isEqualTo("PENDING");
    }

    @Test
    void ca07_10_rejectsTheCodeOfNoviceBank() {
        String alice = newCustomer();

        assertValidationFailure(alice, interbankBody(UUID.randomUUID(), "NOVBNK01", DESTINATION, "250.00", null),
                "destinationBankCode");
        assertThat(transfersOf(alice)).isZero();
    }

    @Test
    void ca07_12_rejectsAnInterbankTransferWithoutBankCode() {
        String alice = newCustomer();

        assertValidationFailure(alice, interbankBody(UUID.randomUUID(), null, EXTERNAL_DESTINATION, "250.00", null),
                "destinationBankCode");
        assertThat(transfersOf(alice)).isZero();
    }

    @Test
    void ca07_12_rejectsAnInternalTransferWithABankCode() {
        String alice = newCustomer();
        String explicitType = "{\"type\":\"INTERNAL\",\"sourceAccountId\":\"" + UUID.randomUUID()
                + "\",\"destinationBankCode\":\"ACMEBK01\",\"destinationAccountNumber\":\"" + DESTINATION
                + "\",\"amount\":\"10.00\",\"currency\":\"USD\"}";
        String defaultType = explicitType.replace("\"type\":\"INTERNAL\",", "");

        assertValidationFailure(alice, explicitType, "destinationBankCode");
        assertValidationFailure(alice, defaultType, "destinationBankCode");
        assertThat(transfersOf(alice)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"SWIFT", "internal", "INTERBANK_EXPRESS", ""})
    void rf07_31_rejectsAnUnknownType(String type) {
        String body = interbankBody(UUID.randomUUID(), BANK_CODE, EXTERNAL_DESTINATION, "250.00", null)
                .replace("\"type\":\"INTERBANK\"", "\"type\":\"" + type + "\"");

        assertValidationFailure(newCustomer(), body, "type");
    }

    @ParameterizedTest
    @CsvSource({
            "ACMEBK0, " + EXTERNAL_DESTINATION + ", destinationBankCode",
            "acmebk01, " + EXTERNAL_DESTINATION + ", destinationBankCode",
            "ACME-K01, " + EXTERNAL_DESTINATION + ", destinationBankCode",
            "ACMEBK01, 40021, destinationAccountNumber",
            "ACMEBK01, 123456789012345678901, destinationAccountNumber",
            "ACMEBK01, 4002193A, destinationAccountNumber"
    })
    void rf07_2_rf07_3_validatesTheBankCodeAndTheExternalNumber(String bankCode, String number, String field) {
        assertValidationFailure(newCustomer(), interbankBody(UUID.randomUUID(), bankCode, number, "250.00", null),
                field);
    }

    @Test
    void rf07_3_acceptsExternalNumbersWithoutTheCheckDigitOfNoviceBank() {
        MvcTestResult shortest = createTransfer(newCustomer(),
                interbankBody(UUID.randomUUID(), BANK_CODE, "400219", "10.00", null), UUID.randomUUID());
        MvcTestResult invalidForNoviceBank = createTransfer(newCustomer(),
                interbankBody(UUID.randomUUID(), BANK_CODE, "731904628558", "10.00", null), UUID.randomUUID());

        assertThat(shortest).hasStatus(202).bodyJson().extractingPath("$.destinationAccountNumber")
                .isEqualTo("**0219");
        assertThat(invalidForNoviceBank).hasStatus(202).bodyJson().extractingPath("$.destinationAccountNumber")
                .isEqualTo("********8558");
    }

    @Test
    void rf07_4_appliesTheLimitsOfAnInternalTransfer() {
        String alice = newCustomer();
        UUID source = UUID.randomUUID();

        assertThat(createTransfer(alice, interbankBody(source, BANK_CODE, EXTERNAL_DESTINATION, "10000.01", null),
                UUID.randomUUID()))
                .hasStatus(422)
                .bodyJson().extractingPath("$.code").isEqualTo("TRANSFER_AMOUNT_LIMIT_EXCEEDED");
        assertValidationFailure(alice, interbankBody(source, BANK_CODE, EXTERNAL_DESTINATION, "10.001", null),
                "amount");
        assertValidationFailure(alice, interbankBody(source, BANK_CODE, EXTERNAL_DESTINATION, "10.00",
                "x".repeat(141)), "description");
        assertThat(transfersOf(alice)).isZero();
    }

    @Test
    void ca07_13_treatsAnOrderWithoutTypeAsInternal() {
        Consumer<String, String> commands = subscribedTo(TestInfrastructure.LEDGER_COMMANDS);
        try (commands) {
            MvcTestResult result = createTransfer(newCustomer(),
                    transferBody(UUID.randomUUID(), DESTINATION, "10.00", null), UUID.randomUUID());

            assertThat(result).hasStatus(202);
            JsonNode transfer = body(result);
            assertThat(transfer.get("type").asString()).isEqualTo("INTERNAL");
            assertThat(transfer.has("destinationBankCode")).isFalse();
            String id = transfer.get("id").asString();
            assertThat(json(awaitRecord(commands, id).value()).get("type").asString())
                    .isEqualTo("PostInternalTransfer");
            assertThat(jdbc.sql("SELECT count(*) FROM payment_instruction WHERE transfer_id = :id")
                    .param("id", UUID.fromString(id)).query(Long.class).single()).isZero();
        }
    }

    @Test
    void replaysARetryAndRefusesTheSameKeyForAnotherBank() {
        String alice = newCustomer();
        UUID key = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        String request = interbankBody(source, BANK_CODE, EXTERNAL_DESTINATION, "250.00", null);

        MvcTestResult first = createTransfer(alice, request, key);
        MvcTestResult second = createTransfer(alice, request, key);
        MvcTestResult otherBank = createTransfer(alice,
                interbankBody(source, "GLOBBK02", EXTERNAL_DESTINATION, "250.00", null), key);

        assertThat(second).hasStatus(202).hasHeader(REPLAYED, "true");
        assertThat(body(second).get("id").asString()).isEqualTo(body(first).get("id").asString());
        assertThat(body(second).get("destinationBankCode").asString()).isEqualTo(BANK_CODE);
        assertThat(otherBank).hasStatus(422).bodyJson().extractingPath("$.code").isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(transfersOf(alice)).isEqualTo(1);
    }

    @Test
    void rf07_16_neverLogsTheFullExternalNumber(CapturedOutput output) {
        accountService.respondWithStatus(500);
        UUID id = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "250.00");
        assertValidationFailure(newCustomer(), interbankBody(UUID.randomUUID(), "NOVBNK01", EXTERNAL_DESTINATION,
                "250.00", null), "destinationBankCode");

        assertThat(output.getOut()).contains("Transfer " + id + " accepted as PENDING (INTERBANK)")
                .doesNotContain(EXTERNAL_DESTINATION);
    }

    private void assertValidationFailure(String subject, String body, String field) {
        int requestsBefore = accountService.requests().size();

        assertThat(createTransfer(subject, body, UUID.randomUUID()))
                .hasStatus(400)
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
                    assertThat(json).extractingPath("$.errors[0].field").isEqualTo(field);
                });
        assertThat(accountService.requests()).hasSize(requestsBefore);
    }

    private long transfersOf(String initiator) {
        return jdbc.sql("SELECT count(*) FROM transfer WHERE initiator_id = :initiator")
                .param("initiator", initiator).query(Long.class).single();
    }
}
