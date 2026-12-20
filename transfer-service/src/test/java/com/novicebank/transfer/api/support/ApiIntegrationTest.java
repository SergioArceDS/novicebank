package com.novicebank.transfer.api.support;

import com.novicebank.transfer.infrastructure.config.security.KeycloakRealmRoleConverter;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.UnsupportedEncodingException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@SpringBootTest(properties = {
        "novicebank.idempotency.in-progress-wait=2s",
        "novicebank.transfers.stuck-check-interval=200ms",
        "management.tracing.export.otlp.enabled=false",
        "management.logging.export.otlp.enabled=false",
        "eureka.client.enabled=false",
        "novicebank.clearing-network.submit-timeout=1s",
        "novicebank.clearing-network.query-timeout=500ms",
        "novicebank.interbank.dispatch-interval=100ms",
        "novicebank.interbank.reconciliation-interval=100ms"
})
@AutoConfigureMockMvc
@AutoConfigureTracing
@Import(TestInfrastructure.class)
public abstract class ApiIntegrationTest {

    protected static final String TRANSFERS = "/api/v1/transfers";
    protected static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    protected static final String REPLAYED = "Idempotent-Replayed";
    protected static final String DESTINATION = "731904628559";
    protected static final String MASKED_DESTINATION = "********8559";
    protected static final String BANK_CODE = "ACMEBK01";
    protected static final String EXTERNAL_DESTINATION = "40021937";
    protected static final String MASKED_EXTERNAL_DESTINATION = "****1937";
    protected static final Duration TIMEOUT = Duration.ofSeconds(30);
    protected static final Instant POSTED_AT = Instant.parse("2026-12-14T16:02:11.034Z");
    protected static final String ACCOUNT_SERVICE_CIRCUIT = "accountService";
    protected static final String CLEARING_NETWORK_CIRCUIT = "clearingNetwork";
    protected static final OffsetDateTime FAR_FUTURE = OffsetDateTime.parse("9999-01-01T00:00:00Z");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    protected MockMvcTester mvc;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected KafkaTemplate<String, String> kafka;

    @Autowired
    private ConsumerFactory<String, String> consumers;

    @Autowired
    protected CircuitBreakerRegistry circuitBreakers;

    protected final AccountServiceStub accountService = AccountServiceStub.instance();

    protected final ClearingNetworkStub network = ClearingNetworkStub.instance();

    private final Map<Consumer<String, String>, List<ConsumerRecord<String, String>>> received =
            new IdentityHashMap<>();

    @DynamicPropertySource
    static void registerAccountServiceStub(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.discovery.client.simple.instances.account-service[0].uri",
                () -> AccountServiceStub.instance().baseUrl());
        registry.add("novicebank.clearing-network.base-url", () -> ClearingNetworkStub.instance().baseUrl());
    }

    @BeforeEach
    void resetAccountService() {
        accountService.reset();
        circuitBreakers.circuitBreaker(ACCOUNT_SERVICE_CIRCUIT).reset();
        network.reset();
        circuitBreakers.circuitBreaker(CLEARING_NETWORK_CIRCUIT).reset();
    }

    protected static String newCustomer() {
        return "customer-" + UUID.randomUUID();
    }

    protected static RequestPostProcessor customer(String subject) {
        return jwt()
                .jwt(token -> token.subject(subject).claim("realm_access", Map.of("roles", List.of("CUSTOMER"))))
                .authorities(new KeycloakRealmRoleConverter());
    }

    protected static String transferBody(UUID sourceAccountId, String destination, String amount, String description) {
        return "{\"sourceAccountId\":\"" + sourceAccountId + "\",\"destinationAccountNumber\":\"" + destination
                + "\",\"amount\":\"" + amount + "\",\"currency\":\"USD\""
                + (description == null ? "" : ",\"description\":\"" + description + "\"") + "}";
    }

    protected static String interbankBody(UUID sourceAccountId, String bankCode, String destination, String amount,
                                          String description) {
        return "{\"type\":\"INTERBANK\",\"sourceAccountId\":\"" + sourceAccountId + "\""
                + (bankCode == null ? "" : ",\"destinationBankCode\":\"" + bankCode + "\"")
                + ",\"destinationAccountNumber\":\"" + destination + "\",\"amount\":\"" + amount
                + "\",\"currency\":\"USD\"" + (description == null ? "" : ",\"description\":\"" + description + "\"")
                + "}";
    }

    protected MvcTestResult createTransfer(String subject, String body, UUID idempotencyKey) {
        return mvc.post().uri(TRANSFERS)
                .with(customer(subject))
                .header(IDEMPOTENCY_KEY, idempotencyKey.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    protected UUID createTransfer(String subject, UUID sourceAccountId, String amount) {
        MvcTestResult result = createTransfer(subject, transferBody(sourceAccountId, DESTINATION, amount, null),
                UUID.randomUUID());
        assertThat(result).hasStatus(202);
        return UUID.fromString(body(result).get("id").asString());
    }

    protected UUID createInterbankTransfer(String subject, UUID sourceAccountId, String amount) {
        MvcTestResult result = createTransfer(subject,
                interbankBody(sourceAccountId, BANK_CODE, EXTERNAL_DESTINATION, amount, null), UUID.randomUUID());
        assertThat(result).hasStatus(202);
        return UUID.fromString(body(result).get("id").asString());
    }

    protected void forceStatus(UUID transferId, String status, String rejectionReason) {
        jdbc.sql("""
                        UPDATE transfer SET status = :status, rejection_reason = :reason,
                            next_network_attempt_at = CASE WHEN :status IN ('FUNDS_RESERVED', 'CONFIRMATION_UNKNOWN')
                                THEN :farFuture END,
                            reconciliation_deadline = CASE WHEN :status IN ('CONFIRMATION_UNKNOWN', 'MANUAL_REVIEW')
                                THEN :farFuture END
                        WHERE id = :id
                        """)
                .param("status", status)
                .param("reason", rejectionReason)
                .param("farFuture", FAR_FUTURE)
                .param("id", transferId)
                .update();
    }

    protected UUID reservedInterbankTransfer(ClearingNetworkStub.Reply... submitReplies) {
        UUID id = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        if (submitReplies.length > 0) {
            network.onSubmit(id, submitReplies);
        }
        sendLedgerEvent(fundsReservedEvent(UUID.randomUUID(), id));
        return id;
    }

    protected void awaitStatus(UUID transferId, String status) {
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(statusOf(transferId)).isEqualTo(status));
    }

    protected List<String> commandTypes(UUID transferId) {
        return outboxTypes(transferId, TestInfrastructure.LEDGER_COMMANDS);
    }

    protected List<String> eventTypes(UUID transferId) {
        return outboxTypes(transferId, TestInfrastructure.TRANSFER_EVENTS);
    }

    private List<String> outboxTypes(UUID transferId, String topic) {
        return jdbc.sql("""
                        SELECT type FROM outbox_message
                        WHERE message_key = :key AND topic = :topic
                        ORDER BY created_at
                        """)
                .param("key", transferId.toString())
                .param("topic", topic)
                .query(String.class).list();
    }

    protected String command(UUID transferId, String type) {
        return jdbc.sql("""
                        SELECT CAST(payload AS text) FROM outbox_message
                        WHERE message_key = :key AND type = :type
                        """)
                .param("key", transferId.toString())
                .param("type", type)
                .query(String.class).single();
    }

    protected String traceIdOfCommand(UUID transferId, String type) {
        String traceparent = jdbc.sql("""
                        SELECT traceparent FROM outbox_message
                        WHERE message_key = :key AND type = :type
                        """)
                .param("key", transferId.toString())
                .param("type", type)
                .query(String.class).single();
        return traceIdOf(traceparent);
    }

    protected static String traceIdOf(String traceparent) {
        assertThat(traceparent).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");
        return traceparent.split("-")[1];
    }

    protected boolean hasPaymentInstruction(UUID transferId) {
        return jdbc.sql("SELECT count(*) FROM payment_instruction WHERE transfer_id = :id")
                .param("id", transferId).query(Long.class).single() == 1;
    }

    protected String statusOf(UUID transferId) {
        return jdbc.sql("SELECT status FROM transfer WHERE id = :id").param("id", transferId)
                .query(String.class).single();
    }

    protected Consumer<String, String> subscribedTo(String topic) {
        Consumer<String, String> consumer = consumers.createConsumer("transfer-it-" + UUID.randomUUID(), null);
        consumer.subscribe(List.of(topic));
        return consumer;
    }

    protected ConsumerRecord<String, String> awaitRecord(Consumer<String, String> consumer, String key, String type) {
        List<ConsumerRecord<String, String>> records = received.computeIfAbsent(consumer, ignored -> new ArrayList<>());
        return await().atMost(TIMEOUT).until(() -> {
            consumer.poll(Duration.ofMillis(200)).forEach(records::add);
            return records.stream()
                    .filter(record -> key.equals(record.key()) && type.equals(typeOf(record)))
                    .findFirst().orElse(null);
        }, record -> record != null);
    }

    private static String typeOf(ConsumerRecord<String, String> record) {
        return JSON.readTree(record.value()).get("type").asString();
    }

    protected ConsumerRecord<String, String> awaitRecord(Consumer<String, String> consumer, String key) {
        List<ConsumerRecord<String, String>> records = received.computeIfAbsent(consumer, ignored -> new ArrayList<>());
        return await().atMost(TIMEOUT).until(() -> {
            consumer.poll(Duration.ofMillis(200)).forEach(records::add);
            return records.stream().filter(record -> key.equals(record.key())).findFirst().orElse(null);
        }, record -> record != null);
    }

    protected UUID completedTransfer(String subject) {
        UUID id = createTransfer(subject, UUID.randomUUID(), "150.00");
        sendLedgerEvent(postedEvent(UUID.randomUUID(), id));
        await().atMost(TIMEOUT).until(() -> statusOf(id).equals("COMPLETED"));
        return id;
    }

    protected UUID rejectedTransfer(String subject, String reason) {
        UUID id = createTransfer(subject, UUID.randomUUID(), "150.00");
        sendLedgerEvent(rejectedEvent(UUID.randomUUID(), id, reason));
        await().atMost(TIMEOUT).until(() -> statusOf(id).equals("REJECTED"));
        return id;
    }

    protected void sendLedgerEvent(String event) {
        String key = JSON.readTree(event).get("payload").get("transferId").asString();
        try {
            kafka.send(TestInfrastructure.LEDGER_EVENTS, key, event).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    protected static String postedEvent(UUID messageId, UUID transferId) {
        return conforming(ledgerEvent(messageId, "InternalTransferPosted", transferId, null));
    }

    protected static String rejectedEvent(UUID messageId, UUID transferId, String reason) {
        return conforming(ledgerEvent(messageId, "LedgerCommandRejected", transferId, reason));
    }

    protected static String reservationRejectedEvent(UUID messageId, UUID transferId, String reason) {
        ObjectNode event = (ObjectNode) JSON.readTree(ledgerEvent(messageId, "LedgerCommandRejected", transferId,
                reason));
        ((ObjectNode) event.get("payload")).put("commandType", "ReserveFunds");
        return conforming(event.toString());
    }

    protected static String fundsReservedEvent(UUID messageId, UUID transferId) {
        return fundsEvent(messageId, "FundsReserved", JSON.createObjectNode()
                .put("transferId", transferId.toString())
                .put("holdId", UUID.randomUUID().toString())
                .put("sourceAccountId", UUID.randomUUID().toString())
                .put("amount", "150.00")
                .put("currency", "USD")
                .put("reservedAt", POSTED_AT.toString()));
    }

    protected static String fundsCapturedEvent(UUID messageId, UUID transferId) {
        return fundsEvent(messageId, "FundsCaptured", JSON.createObjectNode()
                .put("transferId", transferId.toString())
                .put("ledgerTransactionId", UUID.randomUUID().toString())
                .put("sourceAccountId", UUID.randomUUID().toString())
                .put("amount", "150.00")
                .put("currency", "USD")
                .put("postedAt", POSTED_AT.toString()));
    }

    protected static String fundsReleasedEvent(UUID messageId, UUID transferId) {
        return fundsEvent(messageId, "FundsReleased", JSON.createObjectNode()
                .put("transferId", transferId.toString())
                .put("releasedAt", POSTED_AT.toString()));
    }

    private static String fundsEvent(UUID messageId, String type, ObjectNode payload) {
        ObjectNode envelope = JSON.createObjectNode()
                .put("messageId", messageId.toString())
                .put("type", type)
                .put("schemaVersion", 1)
                .put("occurredAt", POSTED_AT.toString());
        envelope.set("payload", payload);
        return conforming(envelope.toString());
    }

    private static String conforming(String message) {
        MessageContracts.assertConforms(message);
        return message;
    }

    protected static String ledgerEvent(UUID messageId, String type, UUID transferId, String reason) {
        ObjectNode payload = JSON.createObjectNode().put("transferId", transferId.toString());
        if (reason != null) {
            payload.put("commandType", "PostInternalTransfer").put("reason", reason);
        } else {
            payload.put("ledgerTransactionId", UUID.randomUUID().toString())
                    .put("sourceAccountId", UUID.randomUUID().toString())
                    .put("sourceOwnerId", "customer-" + UUID.randomUUID())
                    .put("destinationAccountId", UUID.randomUUID().toString())
                    .put("destinationOwnerId", "customer-" + UUID.randomUUID())
                    .put("amount", "150.00")
                    .put("currency", "USD")
                    .put("postedAt", POSTED_AT.toString());
        }
        ObjectNode envelope = JSON.createObjectNode()
                .put("messageId", messageId.toString())
                .put("type", type)
                .put("schemaVersion", 1)
                .put("occurredAt", POSTED_AT.toString());
        envelope.set("payload", payload);
        return envelope.toString();
    }

    protected static JsonNode body(MvcTestResult result) {
        try {
            return JSON.readTree(result.getResponse().getContentAsString());
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    protected static JsonNode json(String value) {
        return JSON.readTree(value);
    }
}
