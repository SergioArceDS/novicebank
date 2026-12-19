package com.novicebank.account.api.support;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.awaitility.Awaitility.await;

public abstract class LedgerMessagingTest extends ApiIntegrationTest {

    protected static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    protected KafkaTemplate<String, String> kafka;

    @Autowired
    protected JsonMapper jsonMapper;

    @Autowired
    private ConsumerFactory<String, String> consumers;

    protected Consumer<String, String> events;
    protected Consumer<String, String> deadLetters;
    private final Map<Consumer<String, String>, List<ConsumerRecord<String, String>>> received = new HashMap<>();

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

    protected void send(String message) throws Exception {
        MessageContracts.assertConforms(message);
        JsonNode envelope = jsonMapper.readTree(message);
        kafka.send(TestInfrastructure.LEDGER_COMMANDS, envelope.get("payload").get("transferId").asString(), message)
                .get(10, TimeUnit.SECONDS);
    }

    protected JsonNode awaitEvent(UUID transferId) {
        return conforming(awaitRecord(events, transferId.toString()));
    }

    protected JsonNode awaitEvent(UUID transferId, String type) {
        return conforming(awaitRecord(events, record -> transferId.toString().equals(record.key())
                && jsonMapper.readTree(record.value()).path("type").asString("").equals(type)));
    }

    protected List<JsonNode> eventsReceived(UUID transferId, String type) {
        return received.getOrDefault(events, List.of()).stream()
                .filter(record -> transferId.toString().equals(record.key()))
                .map(record -> jsonMapper.readTree(record.value()))
                .filter(event -> event.path("type").asString("").equals(type))
                .toList();
    }

    protected ConsumerRecord<String, String> awaitRecord(Consumer<String, String> consumer, String key) {
        return awaitRecord(consumer, record -> key.equals(record.key()));
    }

    protected ConsumerRecord<String, String> awaitRecord(Consumer<String, String> consumer,
                                                         Predicate<ConsumerRecord<String, String>> matching) {
        List<ConsumerRecord<String, String>> records = received.computeIfAbsent(consumer, ignored -> new ArrayList<>());
        return await().atMost(TIMEOUT).until(() -> {
            consumer.poll(Duration.ofMillis(200)).forEach(records::add);
            return records.stream().filter(matching).findFirst().orElse(null);
        }, record -> record != null);
    }

    protected String envelope(UUID messageId, String type, ObjectNode payload) {
        ObjectNode envelope = jsonMapper.createObjectNode()
                .put("messageId", messageId.toString())
                .put("type", type)
                .put("schemaVersion", 1)
                .put("occurredAt", clock.peek().toString());
        envelope.set("payload", payload);
        return envelope.toString();
    }

    private JsonNode conforming(ConsumerRecord<String, String> record) {
        MessageContracts.assertConforms(record.value());
        return jsonMapper.readTree(record.value());
    }

    private Consumer<String, String> subscribedTo(String topic) {
        Consumer<String, String> consumer = consumers.createConsumer("ledger-it-" + UUID.randomUUID(), null);
        consumer.subscribe(List.of(topic));
        return consumer;
    }
}
