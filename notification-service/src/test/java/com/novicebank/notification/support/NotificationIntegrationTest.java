package com.novicebank.notification.support;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.awaitility.Awaitility.await;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "management.logging.export.otlp.enabled=false",
        "novicebank.notices.dispatch-interval=100ms",
        "spring.mail.properties.mail.smtp.connectiontimeout=1000",
        "spring.mail.properties.mail.smtp.timeout=1000",
        "spring.mail.properties.mail.smtp.writetimeout=1000",
        "novicebank.messaging.retry-initial-interval=100ms",
        "novicebank.messaging.retry-max-interval=200ms",
        "novicebank.messaging.max-retries=3"
})
@Import(TestInfrastructure.class)
public abstract class NotificationIntegrationTest {

    protected static final Duration TIMEOUT = Duration.ofSeconds(30);

    private static final String CONSUMER_GROUP = "notification-service";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected KeycloakStub keycloak;

    @Autowired
    protected Mailpit mailpit;

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Autowired
    private KafkaAdmin kafkaAdmin;

    @Autowired
    private ConsumerFactory<String, String> consumers;

    private Consumer<String, String> deadLetters;
    private final List<ConsumerRecord<String, String>> deadLettersReceived = new ArrayList<>();

    @BeforeEach
    void subscribeToDeadLetters() {
        deadLetters = consumers.createConsumer("notification-it-" + UUID.randomUUID(), null);
        deadLetters.subscribe(List.of(TestInfrastructure.TRANSFER_EVENTS_DLT));
    }

    @AfterEach
    void closeDeadLetters() {
        deadLetters.close();
    }

    protected RecordMetadata send(String message) throws Exception {
        String key = JSON.readTree(message).path("payload").path("transferId").asString(UUID.randomUUID().toString());
        return kafka.send(TestInfrastructure.TRANSFER_EVENTS, key, message).get(10, TimeUnit.SECONDS)
                .getRecordMetadata();
    }

    protected void awaitConsumed(RecordMetadata sent) {
        TopicPartition partition = new TopicPartition(sent.topic(), sent.partition());
        try (AdminClient admin = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            await().atMost(TIMEOUT).until(() -> {
                Map<TopicPartition, OffsetAndMetadata> offsets = admin.listConsumerGroupOffsets(CONSUMER_GROUP)
                        .partitionsToOffsetAndMetadata().get(10, TimeUnit.SECONDS);
                OffsetAndMetadata committed = offsets.get(partition);
                return committed != null && committed.offset() > sent.offset();
            });
        }
    }

    protected List<Map<String, Object>> notices(UUID transferId) {
        return jdbc.sql("""
                        SELECT id, message_id, type, recipient_id, status, transfer_type, amount, currency,
                               destination_account_masked, destination_bank_code, rejection_reason, occurred_at,
                               attempts, next_attempt_at, created_at, finished_at
                        FROM notice WHERE transfer_id = :transferId ORDER BY type
                        """)
                .param("transferId", transferId)
                .query()
                .listOfRows();
    }

    protected List<Map<String, Object>> awaitNotices(UUID transferId, int count) {
        return await().atMost(TIMEOUT).until(() -> notices(transferId), rows -> rows.size() == count);
    }

    protected boolean inInbox(UUID messageId) {
        return jdbc.sql("SELECT count(*) FROM inbox_message WHERE message_id = :messageId")
                .param("messageId", messageId)
                .query(Long.class)
                .single() == 1;
    }

    protected ConsumerRecord<String, String> awaitDeadLetter(UUID transferId) {
        return await().atMost(TIMEOUT).until(() -> deadLetter(transferId), Optional::isPresent).orElseThrow();
    }

    protected Optional<ConsumerRecord<String, String>> deadLetter(UUID transferId) {
        deadLetters.poll(Duration.ofMillis(200)).forEach(deadLettersReceived::add);
        return deadLettersReceived.stream().filter(record -> transferId.toString().equals(record.key())).findFirst();
    }

    protected TestCustomer registeredCustomer() {
        String id = "customer-" + UUID.randomUUID();
        String email = UUID.randomUUID() + "@novicebank.test";
        keycloak.addUser(id, email, true);
        return new TestCustomer(id, email);
    }

    protected Map<String, Object> awaitNotice(UUID transferId, String type,
                                              Predicate<Map<String, Object>> condition) {
        return await().atMost(TIMEOUT).until(() -> notices(transferId).stream()
                .filter(row -> type.equals(row.get("type"))).findFirst().orElse(Map.of()),
                row -> !row.isEmpty() && condition.test(row));
    }

    protected Map<String, Object> awaitStatus(UUID transferId, String type, String status) {
        return awaitNotice(transferId, type, row -> status.equals(row.get("status")));
    }

    protected List<Mailpit.Email> awaitEmails(String address, int count) {
        return await().atMost(TIMEOUT).until(() -> mailpit.messagesTo(address), emails -> emails.size() == count);
    }

    public record TestCustomer(String id, String email) {
    }
}
