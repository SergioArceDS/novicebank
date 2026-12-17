package com.novicebank.account.api;

import com.novicebank.account.api.support.ApiIntegrationTest;
import com.novicebank.account.api.support.MessageContracts;
import com.novicebank.account.api.support.TestInfrastructure;
import com.novicebank.account.application.port.in.PostInternalTransferCommand;
import com.novicebank.account.application.port.in.PostInternalTransferUseCase;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.OwnerId;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@ExtendWith(OutputCaptureExtension.class)
class LedgerCommandsIT extends ApiIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Autowired
    private ConsumerFactory<String, String> consumers;

    @Autowired
    private PostInternalTransferUseCase postInternalTransfer;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private Tracer tracer;

    private Consumer<String, String> events;
    private Consumer<String, String> deadLetters;
    private final List<ConsumerRecord<String, String>> received = new ArrayList<>();

    @BeforeEach
    void subscribe() {
        events = subscribedTo(TestInfrastructure.LEDGER_EVENTS);
        deadLetters = subscribedTo(TestInfrastructure.LEDGER_COMMANDS_DLT);
    }

    @AfterEach
    void close() {
        events.close();
        deadLetters.close();
    }

    @Test
    void postsATransferAndPublishesInternalTransferPosted() throws Exception {
        String alice = newCustomer();
        UUID source = openAccount(alice, "USD");
        deposit(alice, source, "1000.00", "USD");
        String bob = newCustomer();
        UUID destination = openAccount(bob, "USD");
        String destinationNumber = numberOf(bob, destination);
        UUID transferId = UUID.randomUUID();

        send(command(UUID.randomUUID(), transferId, alice, source, destinationNumber, "150.00", "Dinner"));

        JsonNode event = awaitEvent(events, transferId);
        assertThat(event.get("type").asString()).isEqualTo("InternalTransferPosted");
        assertThat(event.get("schemaVersion").asInt()).isEqualTo(1);
        JsonNode payload = event.get("payload");
        assertThat(payload.get("transferId").asString()).isEqualTo(transferId.toString());
        assertThat(payload.get("sourceAccountId").asString()).isEqualTo(source.toString());
        assertThat(payload.get("destinationAccountId").asString()).isEqualTo(destination.toString());
        assertThat(payload.get("sourceOwnerId").asString()).isEqualTo(alice);
        assertThat(payload.get("destinationOwnerId").asString()).isEqualTo(bob);
        assertThat(payload.get("amount").asString()).isEqualTo("150.00");
        assertThat(payload.get("currency").asString()).isEqualTo("USD");
        assertThat(event.toString()).doesNotContain(destinationNumber);

        assertThat(getAccount(alice, source).get("balance").asString()).isEqualTo("850.00");
        assertThat(getAccount(bob, destination).get("balance").asString()).isEqualTo("150.00");
    }

    @Test
    void showsBothLegsInTheStatementsWithMaskedCounterparties() throws Exception {
        String alice = newCustomer();
        UUID source = openAccount(alice, "USD");
        deposit(alice, source, "100.00", "USD");
        String bob = newCustomer();
        UUID destination = openAccount(bob, "USD");
        String sourceNumber = numberOf(alice, source);
        String destinationNumber = numberOf(bob, destination);
        UUID transferId = UUID.randomUUID();

        send(command(UUID.randomUUID(), transferId, alice, source, destinationNumber, "40.00", null));
        awaitEvent(events, transferId);

        JsonNode debit = latestEntry(alice, source);
        assertThat(debit.get("type").asString()).isEqualTo("TRANSFER_OUT");
        assertThat(debit.get("direction").asString()).isEqualTo("DEBIT");
        assertThat(debit.get("balanceAfter").asString()).isEqualTo("60.00");
        assertThat(debit.get("description").asString()).isEqualTo("Internal transfer");
        assertThat(debit.get("counterpartyAccountNumber").asString()).isEqualTo(masked(destinationNumber));

        JsonNode credit = latestEntry(bob, destination);
        assertThat(credit.get("type").asString()).isEqualTo("TRANSFER_IN");
        assertThat(credit.get("direction").asString()).isEqualTo("CREDIT");
        assertThat(credit.get("counterpartyAccountNumber").asString()).isEqualTo(masked(sourceNumber));
    }

    @Test
    void ca05_7_appliesADuplicatedMessageOnlyOnce(CapturedOutput output) throws Exception {
        String alice = newCustomer();
        UUID source = openAccount(alice, "USD");
        deposit(alice, source, "100.00", "USD");
        String bob = newCustomer();
        UUID destination = openAccount(bob, "USD");
        UUID messageId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        String message = command(messageId, transferId, alice, source, numberOf(bob, destination), "30.00", null);

        send(message);
        awaitEvent(events, transferId);
        send(message);

        await().atMost(TIMEOUT).until(() -> output.getOut().contains("Discarded duplicate message " + messageId));
        assertThat(getAccount(alice, source).get("balance").asString()).isEqualTo("70.00");
        assertThat(getAccount(bob, destination).get("balance").asString()).isEqualTo("30.00");
        assertThat(jdbc.sql("SELECT count(*) FROM ledger_transaction WHERE transfer_id = :id")
                .param("id", transferId).query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("SELECT count(*) FROM outbox_message WHERE message_key = :key")
                .param("key", transferId.toString()).query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    void rejectsATransferWithoutEnoughFundsAndChangesNothing() throws Exception {
        String alice = newCustomer();
        UUID source = openAccount(alice, "USD");
        deposit(alice, source, "100.00", "USD");
        String bob = newCustomer();
        UUID destination = openAccount(bob, "USD");
        UUID transferId = UUID.randomUUID();

        send(command(UUID.randomUUID(), transferId, alice, source, numberOf(bob, destination), "100.01", null));

        JsonNode event = awaitEvent(events, transferId);
        assertThat(event.get("type").asString()).isEqualTo("LedgerCommandRejected");
        assertThat(event.get("payload").get("reason").asString()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(event.get("payload").get("commandType").asString()).isEqualTo("PostInternalTransfer");
        assertThat(getAccount(alice, source).get("balance").asString()).isEqualTo("100.00");
        assertThat(getAccount(bob, destination).get("balance").asString()).isEqualTo("0.00");
    }

    @Test
    void ca05_11_rejectsACommandWhoseInitiatorDoesNotOwnTheSource() throws Exception {
        String bob = newCustomer();
        UUID bobsAccount = openAccount(bob, "USD");
        deposit(bob, bobsAccount, "500.00", "USD");
        String mallory = newCustomer();
        UUID mallorysAccount = openAccount(mallory, "USD");
        UUID transferId = UUID.randomUUID();

        send(command(UUID.randomUUID(), transferId, mallory, bobsAccount, numberOf(mallory, mallorysAccount),
                "100.00", null));

        JsonNode event = awaitEvent(events, transferId);
        assertThat(event.get("payload").get("reason").asString()).isEqualTo("SOURCE_ACCOUNT_NOT_FOUND");
        assertThat(getAccount(bob, bobsAccount).get("balance").asString()).isEqualTo("500.00");
    }

    @Test
    void ca05_13_sendsMalformedMessagesToTheDeadLetterTopicWithoutRetrying(CapturedOutput output) {
        String notJson = UUID.randomUUID().toString();
        String invalidAmount = UUID.randomUUID().toString();
        String destination = AccountNumber.random(new java.util.Random()).value();
        String malformed = command(UUID.randomUUID(), UUID.fromString(invalidAmount), newCustomer(),
                UUID.randomUUID(), destination, "-5.00", null);

        kafka.send(TestInfrastructure.LEDGER_COMMANDS, notJson, "{not json");
        kafka.send(TestInfrastructure.LEDGER_COMMANDS, invalidAmount, malformed);

        assertThat(awaitRecord(deadLetters, notJson).value()).isEqualTo("{not json");
        assertThat(awaitRecord(deadLetters, invalidAmount).value()).isEqualTo(malformed);
        assertThat(output.getOut()).doesNotContain("will be retried").doesNotContain(destination);
        assertThat(jdbc.sql("SELECT count(*) FROM ledger_transaction WHERE transfer_id = :id")
                .param("id", UUID.fromString(invalidAmount)).query(Long.class).single()).isZero();
    }

    @Test
    void continuesTheTraceOfTheCommandInThePublishedEvent() throws Exception {
        String alice = newCustomer();
        UUID source = openAccount(alice, "USD");
        deposit(alice, source, "10.00", "USD");
        String bob = newCustomer();
        UUID destination = openAccount(bob, "USD");
        UUID transferId = UUID.randomUUID();
        String message = command(UUID.randomUUID(), transferId, alice, source, numberOf(bob, destination), "1.00",
                null);

        Span producer = tracer.nextSpan().name("transfer-service outbox publish").start();
        try (Tracer.SpanInScope ignored = tracer.withSpan(producer)) {
            send(message);
        } finally {
            producer.end();
        }

        ConsumerRecord<String, String> event = awaitRecord(events, transferId.toString());
        Header traceparent = event.headers().lastHeader("traceparent");
        assertThat(traceparent).isNotNull();
        assertThat(new String(traceparent.value(), StandardCharsets.UTF_8)).contains(producer.context().traceId());
        assertThat(new String(event.headers().lastHeader("type").value(), StandardCharsets.UTF_8))
                .isEqualTo("InternalTransferPosted");
    }

    @Test
    void ca05_4_neverOverdrawsUnderConcurrentTransfers() throws Exception {
        String alice = newCustomer();
        UUID source = openAccount(alice, "USD");
        deposit(alice, source, "100.00", "USD");
        String bob = newCustomer();
        UUID destination = openAccount(bob, "USD");
        AccountNumber destinationNumber = new AccountNumber(numberOf(bob, destination));

        concurrently(10, index -> {
            postInternalTransfer.post(new PostInternalTransferCommand(UUID.randomUUID(), UUID.randomUUID(),
                    new OwnerId(alice), new AccountId(source), destinationNumber, new BigDecimal("20.00"), "USD",
                    null));
            return null;
        });

        assertThat(getAccount(alice, source).get("balance").asString()).isEqualTo("0.00");
        assertThat(getAccount(bob, destination).get("balance").asString()).isEqualTo("100.00");
        assertThat(jdbc.sql("""
                        SELECT count(*) FROM ledger_entry WHERE account_id = :id AND type = 'TRANSFER_OUT'
                        """)
                .param("id", source).query(Long.class).single()).isEqualTo(5L);
    }

    @Test
    void ca05_5_completesCrossedTransfersWithoutDeadlocks() throws Exception {
        String alice = newCustomer();
        UUID aliceAccount = openAccount(alice, "USD");
        deposit(alice, aliceAccount, "500.00", "USD");
        String bob = newCustomer();
        UUID bobAccount = openAccount(bob, "USD");
        deposit(bob, bobAccount, "500.00", "USD");
        AccountNumber aliceNumber = new AccountNumber(numberOf(alice, aliceAccount));
        AccountNumber bobNumber = new AccountNumber(numberOf(bob, bobAccount));

        concurrently(20, index -> {
            boolean fromAlice = index % 2 == 0;
            postInternalTransfer.post(new PostInternalTransferCommand(UUID.randomUUID(), UUID.randomUUID(),
                    new OwnerId(fromAlice ? alice : bob), new AccountId(fromAlice ? aliceAccount : bobAccount),
                    fromAlice ? bobNumber : aliceNumber, new BigDecimal("10.00"), "USD", null));
            return null;
        });

        assertThat(getAccount(alice, aliceAccount).get("balance").asString()).isEqualTo("500.00");
        assertThat(getAccount(bob, bobAccount).get("balance").asString()).isEqualTo("500.00");
        assertThat(jdbc.sql("""
                        SELECT count(*) FROM ledger_transaction t
                        JOIN ledger_entry e ON e.transaction_id = t.id
                        WHERE e.account_id = :id AND t.type = 'INTERNAL_TRANSFER'
                        """)
                .param("id", aliceAccount).query(Long.class).single()).isEqualTo(20L);
    }

    private Consumer<String, String> subscribedTo(String topic) {
        Consumer<String, String> consumer = consumers.createConsumer("ledger-commands-it-" + UUID.randomUUID(), null);
        consumer.subscribe(List.of(topic));
        return consumer;
    }

    private void send(String message) throws Exception {
        MessageContracts.assertConforms(message);
        JsonNode envelope = jsonMapper.readTree(message);
        kafka.send(TestInfrastructure.LEDGER_COMMANDS, envelope.get("payload").get("transferId").asString(), message)
                .get(10, TimeUnit.SECONDS);
    }

    private JsonNode awaitEvent(Consumer<String, String> consumer, UUID transferId) {
        String event = awaitRecord(consumer, transferId.toString()).value();
        MessageContracts.assertConforms(event);
        return jsonMapper.readTree(event);
    }

    private ConsumerRecord<String, String> awaitRecord(Consumer<String, String> consumer, String key) {
        return await().atMost(TIMEOUT).until(() -> {
            consumer.poll(Duration.ofMillis(200)).forEach(received::add);
            return received.stream().filter(record -> key.equals(record.key())).findFirst().orElse(null);
        }, record -> record != null);
    }

    private String command(UUID messageId, UUID transferId, String initiator, UUID sourceAccountId,
                           String destinationAccountNumber, String amount, String description) {
        ObjectNode payload = jsonMapper.createObjectNode()
                .put("transferId", transferId.toString())
                .put("initiatorId", initiator)
                .put("sourceAccountId", sourceAccountId.toString())
                .put("destinationAccountNumber", destinationAccountNumber)
                .put("amount", amount)
                .put("currency", "USD");
        if (description != null) {
            payload.put("description", description);
        }
        ObjectNode envelope = jsonMapper.createObjectNode()
                .put("messageId", messageId.toString())
                .put("type", "PostInternalTransfer")
                .put("schemaVersion", 1)
                .put("occurredAt", clock.peek().toString());
        envelope.set("payload", payload);
        return envelope.toString();
    }

    private String numberOf(String owner, UUID accountId) {
        return getAccount(owner, accountId).get("number").asString();
    }

    private JsonNode latestEntry(String owner, UUID accountId) {
        return body(mvc.get().uri(ACCOUNTS + "/" + accountId + "/entries?limit=1").with(customer(owner)).exchange())
                .get("items").get(0);
    }

    private static String masked(String number) {
        return "********" + number.substring(number.length() - 4);
    }
}
