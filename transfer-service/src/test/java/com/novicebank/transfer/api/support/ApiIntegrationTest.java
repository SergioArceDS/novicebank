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
        "eureka.client.enabled=false"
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
    protected static final Duration TIMEOUT = Duration.ofSeconds(30);
    protected static final Instant POSTED_AT = Instant.parse("2026-12-14T16:02:11.034Z");
    protected static final String ACCOUNT_SERVICE_CIRCUIT = "accountService";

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

    private final Map<Consumer<String, String>, List<ConsumerRecord<String, String>>> received =
            new IdentityHashMap<>();

    @DynamicPropertySource
    static void registerAccountServiceStub(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.discovery.client.simple.instances.account-service[0].uri",
                () -> AccountServiceStub.instance().baseUrl());
    }

    @BeforeEach
    void resetAccountService() {
        accountService.reset();
        circuitBreakers.circuitBreaker(ACCOUNT_SERVICE_CIRCUIT).reset();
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

    protected String statusOf(UUID transferId) {
        return jdbc.sql("SELECT status FROM transfer WHERE id = :id").param("id", transferId)
                .query(String.class).single();
    }

    protected Consumer<String, String> subscribedTo(String topic) {
        Consumer<String, String> consumer = consumers.createConsumer("transfer-it-" + UUID.randomUUID(), null);
        consumer.subscribe(List.of(topic));
        return consumer;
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
