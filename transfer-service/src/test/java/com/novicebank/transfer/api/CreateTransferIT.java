package com.novicebank.transfer.api;

import com.novicebank.transfer.api.support.ApiIntegrationTest;
import com.novicebank.transfer.api.support.MessageContracts;
import com.novicebank.transfer.api.support.TestInfrastructure;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.cloud.client.discovery.simple.InstanceProperties;
import org.springframework.cloud.client.discovery.simple.SimpleDiscoveryProperties;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class CreateTransferIT extends ApiIntegrationTest {

    private static final String ACCOUNT_SERVICE = "account-service";

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private SimpleDiscoveryProperties discovery;

    @Test
    void ca05_1_acceptsAnEligibleTransferAsPendingWithItsLocation() {
        String alice = newCustomer();
        UUID source = UUID.randomUUID();

        MvcTestResult result = createTransfer(alice, transferBody(source, DESTINATION, "150.00", "Dinner"),
                UUID.randomUUID());

        assertThat(result).hasStatus(202);
        JsonNode transfer = body(result);
        UUID id = UUID.fromString(transfer.get("id").asString());
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/v1/transfers/" + id);
        assertThat(transfer.get("type").asString()).isEqualTo("INTERNAL");
        assertThat(transfer.get("status").asString()).isEqualTo("PENDING");
        assertThat(transfer.get("sourceAccountId").asString()).isEqualTo(source.toString());
        assertThat(transfer.get("destinationAccountNumber").asString()).isEqualTo(MASKED_DESTINATION);
        assertThat(transfer.get("amount").asString()).isEqualTo("150.00");
        assertThat(transfer.get("currency").asString()).isEqualTo("USD");
        assertThat(transfer.get("description").asString()).isEqualTo("Dinner");
        assertThat(transfer.has("createdAt")).isTrue();
        assertThat(transfer.has("completedAt")).isFalse();
        assertThat(transfer.has("rejectionReason")).isFalse();
        assertThat(statusOf(id)).isEqualTo("PENDING");
    }

    @Test
    void asksAccountServiceWithTheCustomersTokenAndTheFullNumberInTheBody() {
        UUID source = UUID.randomUUID();

        createTransfer(newCustomer(), source, "25.50");

        assertThat(accountService.requests()).singleElement().satisfies(request -> {
            assertThat(request.method()).isEqualTo("POST");
            assertThat(request.path()).isEqualTo("/api/v1/transfer-eligibility-checks");
            assertThat(request.authorization()).isEqualTo("Bearer token");
            JsonNode body = json(request.body());
            assertThat(body.get("sourceAccountId").asString()).isEqualTo(source.toString());
            assertThat(body.get("destinationAccountNumber").asString()).isEqualTo(DESTINATION);
            assertThat(body.get("amount").asString()).isEqualTo("25.50");
            assertThat(body.get("currency").asString()).isEqualTo("USD");
        });
    }

    @Test
    void storesOnlyTheMaskedNumberInTheTransfer() {
        UUID id = createTransfer(newCustomer(), UUID.randomUUID(), "10.00");

        assertThat(jdbc.sql("SELECT destination_account_number_masked FROM transfer WHERE id = :id")
                .param("id", id).query(String.class).single()).isEqualTo(MASKED_DESTINATION);
    }

    @Test
    void publishesPostInternalTransferWithTheTraceOfTheRequest() {
        Consumer<String, String> commands = subscribedTo(TestInfrastructure.LEDGER_COMMANDS);
        try (commands) {
            String alice = newCustomer();
            UUID source = UUID.randomUUID();
            UUID id = createTransfer(alice, source, "150.00");

            ConsumerRecord<String, String> record = awaitRecord(commands, id.toString());
            MessageContracts.assertConforms(record.value());

            JsonNode envelope = json(record.value());
            assertThat(envelope.get("type").asString()).isEqualTo("PostInternalTransfer");
            assertThat(envelope.get("schemaVersion").asInt()).isEqualTo(1);
            assertThat(envelope.has("messageId")).isTrue();
            assertThat(envelope.has("occurredAt")).isTrue();
            JsonNode payload = envelope.get("payload");
            assertThat(payload.get("transferId").asString()).isEqualTo(id.toString());
            assertThat(payload.get("initiatorId").asString()).isEqualTo(alice);
            assertThat(payload.get("sourceAccountId").asString()).isEqualTo(source.toString());
            assertThat(payload.get("destinationAccountNumber").asString()).isEqualTo(DESTINATION);
            assertThat(payload.get("amount").asString()).isEqualTo("150.00");
            assertThat(payload.get("currency").asString()).isEqualTo("USD");
            assertThat(payload.has("description")).isFalse();
            assertThat(header(record, "type")).isEqualTo("PostInternalTransfer");
            String storedTraceparent = jdbc.sql("SELECT traceparent FROM outbox_message WHERE message_key = :key")
                    .param("key", id.toString()).query(String.class).single();
            assertThat(storedTraceparent).isNotNull();
            assertThat(header(record, "traceparent")).contains(storedTraceparent.split("-")[1]);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"INSUFFICIENT_FUNDS", "SOURCE_ACCOUNT_NOT_FOUND", "DESTINATION_ACCOUNT_NOT_FOUND",
            "SAME_ACCOUNT", "CURRENCY_MISMATCH", "ACCOUNT_NOT_ACTIVE"})
    void ca05_2_answers422WithTheReasonOfThePreCheckAndCreatesNothing(String reason) {
        String alice = newCustomer();
        accountService.respondRejected(reason);

        assertThat(createTransfer(alice, transferBody(UUID.randomUUID(), DESTINATION, "150.00", null),
                UUID.randomUUID()))
                .hasStatus(422)
                .bodyJson().extractingPath("$.code").isEqualTo(reason);
        assertThat(transfersOf(alice)).isZero();
    }

    @Test
    void rf05_5_doesNotConsumeTheKeyWhenThePreCheckRejects() {
        String alice = newCustomer();
        UUID key = UUID.randomUUID();
        String request = transferBody(UUID.randomUUID(), DESTINATION, "150.00", null);
        accountService.respondRejected("INSUFFICIENT_FUNDS");
        assertThat(createTransfer(alice, request, key)).hasStatus(422);

        accountService.respondEligible();
        MvcTestResult retry = createTransfer(alice, request, key);

        assertThat(retry).hasStatus(202);
        assertThat(retry.getResponse().getHeader(REPLAYED)).isNull();
        assertThat(transfersOf(alice)).isEqualTo(1);
    }

    @Test
    void ca05_6_replaysARetryWithoutAskingOrMovingAnythingAgain() {
        String alice = newCustomer();
        UUID key = UUID.randomUUID();
        String request = transferBody(UUID.randomUUID(), DESTINATION, "150.00", "Rent");

        MvcTestResult first = createTransfer(alice, request, key);
        MvcTestResult second = createTransfer(alice, request, key);

        assertThat(first).hasStatus(202);
        assertThat(second).hasStatus(202).hasHeader(REPLAYED, "true");
        assertThat(body(second).get("id").asString()).isEqualTo(body(first).get("id").asString());
        assertThat(second.getResponse().getHeader("Location")).isEqualTo(first.getResponse().getHeader("Location"));
        assertThat(accountService.requests()).hasSize(1);
        assertThat(transfersOf(alice)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM outbox_message WHERE message_key = :key")
                .param("key", body(first).get("id").asString()).query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    void rejectsAKeyReusedWithADifferentRequest() {
        String alice = newCustomer();
        UUID key = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        assertThat(createTransfer(alice, transferBody(source, DESTINATION, "150.00", null), key)).hasStatus(202);

        assertThat(createTransfer(alice, transferBody(source, DESTINATION, "150.01", null), key))
                .hasStatus(422)
                .bodyJson().extractingPath("$.code").isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void rf05_6_acceptsTheTransferWhenThePreCheckTimesOut(CapturedOutput output) {
        String alice = newCustomer();
        double before = unavailableChecks();
        accountService.respondEligibleAfter(Duration.ofMillis(2500));

        long start = System.nanoTime();
        MvcTestResult result = createTransfer(alice, transferBody(UUID.randomUUID(), DESTINATION, "10.00", null),
                UUID.randomUUID());

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(3000));
        assertThat(result).hasStatus(202).bodyJson().extractingPath("$.status").isEqualTo("PENDING");
        assertThat(accountService.requests()).hasSize(2);
        assertThat(unavailableChecks()).isEqualTo(before + 1);
        assertThat(output.getOut()).contains("The eligibility check was not available");
    }

    @Test
    void ca05_8_acceptsTheTransferWhenAccountServiceFails() {
        double before = unavailableChecks();
        accountService.respondWithStatus(503);
        assertThat(createTransfer(newCustomer(), transferBody(UUID.randomUUID(), DESTINATION, "10.00", null),
                UUID.randomUUID())).hasStatus(202);
        assertThat(accountService.requests()).hasSize(2);

        accountService.dropConnections();
        assertThat(createTransfer(newCustomer(), transferBody(UUID.randomUUID(), DESTINATION, "10.00", null),
                UUID.randomUUID())).hasStatus(202);
        assertThat(accountService.requests()).hasSize(4);

        assertThat(unavailableChecks()).isEqualTo(before + 2);
    }

    @Test
    void rf05_6_acceptsTheTransferWhenNoInstanceOfAccountServiceIsRegistered(CapturedOutput output) {
        double before = unavailableChecks();
        List<InstanceProperties> registered = discovery.getInstances().remove(ACCOUNT_SERVICE);
        try {
            MvcTestResult result = createTransfer(newCustomer(),
                    transferBody(UUID.randomUUID(), DESTINATION, "10.00", null), UUID.randomUUID());

            assertThat(result).hasStatus(202).bodyJson().extractingPath("$.status").isEqualTo("PENDING");
        } finally {
            discovery.getInstances().put(ACCOUNT_SERVICE, registered);
        }
        assertThat(unavailableChecks()).isEqualTo(before + 1);
        assertThat(accountService.requests()).isEmpty();
        assertThat(output.getOut()).contains("no registered instance of account-service");
    }

    @Test
    void ca05_12_rejectsAnInvalidCheckDigitWithoutAskingAccountService(CapturedOutput output) {
        String invalid = "731904628558";

        assertThat(createTransfer(newCustomer(), transferBody(UUID.randomUUID(), invalid, "10.00", null),
                UUID.randomUUID()))
                .hasStatus(400)
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
                    assertThat(json).extractingPath("$.errors[0].field").isEqualTo("destinationAccountNumber");
                });
        assertThat(accountService.requests()).isEmpty();
        assertThat(output.getOut()).doesNotContain(invalid);
    }

    @Test
    void rf05_4_rejectsAmountsAboveTheLimitWithoutAskingAccountService() {
        assertThat(createTransfer(newCustomer(), transferBody(UUID.randomUUID(), DESTINATION, "10000.01", null),
                UUID.randomUUID()))
                .hasStatus(422)
                .bodyJson().extractingPath("$.code").isEqualTo("TRANSFER_AMOUNT_LIMIT_EXCEEDED");
        assertThat(accountService.requests()).isEmpty();

        assertThat(createTransfer(newCustomer(), transferBody(UUID.randomUUID(), DESTINATION, "10000.00", null),
                UUID.randomUUID())).hasStatus(202);
    }

    @Test
    void rf05_2_validatesAmountDescriptionAndCurrency() {
        String alice = newCustomer();
        UUID source = UUID.randomUUID();

        assertThat(createTransfer(alice, transferBody(source, DESTINATION, "10.001", null), UUID.randomUUID()))
                .hasStatus(400).bodyJson().extractingPath("$.errors[0].field").isEqualTo("amount");
        assertThat(createTransfer(alice, transferBody(source, DESTINATION, "0.00", null), UUID.randomUUID()))
                .hasStatus(400).bodyJson().extractingPath("$.errors[0].field").isEqualTo("amount");
        assertThat(createTransfer(alice, transferBody(source, DESTINATION, "10.00", "x".repeat(141)),
                UUID.randomUUID()))
                .hasStatus(400).bodyJson().extractingPath("$.errors[0].field").isEqualTo("description");
        assertThat(createTransfer(alice, transferBody(source, DESTINATION, "10.00", null).replace("USD", "ABC"),
                UUID.randomUUID()))
                .hasStatus(400).bodyJson().extractingPath("$.errors[0].field").isEqualTo("currency");
        assertThat(accountService.requests()).isEmpty();
        assertThat(transfersOf(alice)).isZero();
    }

    @Test
    void requiresAnIdempotencyKeyAndAToken() {
        String request = transferBody(UUID.randomUUID(), DESTINATION, "10.00", null);

        assertThat(mvc.post().uri(TRANSFERS).with(customer(newCustomer()))
                .contentType(MediaType.APPLICATION_JSON).content(request))
                .hasStatus(400)
                .bodyJson().extractingPath("$.code").isEqualTo("IDEMPOTENCY_KEY_MISSING");
        assertThat(mvc.post().uri(TRANSFERS).header(IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(request))
                .hasStatus(401)
                .bodyJson().extractingPath("$.code").isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void ca05_15_neverLogsTheFullDestinationNumber(CapturedOutput output) {
        accountService.respondWithStatus(500);
        UUID id = createTransfer(newCustomer(), UUID.randomUUID(), "10.00");

        assertThat(output.getOut()).contains("Transfer " + id + " accepted as PENDING (INTERNAL)")
                .doesNotContain(DESTINATION);
    }

    private long transfersOf(String initiator) {
        return jdbc.sql("SELECT count(*) FROM transfer WHERE initiator_id = :initiator")
                .param("initiator", initiator).query(Long.class).single();
    }

    private double unavailableChecks() {
        return meterRegistry.counter("transfers.eligibility.unavailable").count();
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        assertThat(header).as("header %s", name).isNotNull();
        return new String(header.value(), StandardCharsets.UTF_8);
    }
}
