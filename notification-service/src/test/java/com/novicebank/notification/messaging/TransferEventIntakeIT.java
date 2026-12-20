package com.novicebank.notification.messaging;

import com.novicebank.notification.support.MessageContracts;
import com.novicebank.notification.support.NotificationIntegrationTest;
import com.novicebank.notification.support.TransferEvents;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class TransferEventIntakeIT extends NotificationIntegrationTest {

    @Test
    void internalCompletedCreatesPendingNoticesForBothCustomers() throws Exception {
        UUID messageId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        String alice = customer();
        String bob = customer();

        send(conforming(TransferEvents.internalCompleted(messageId, transferId, alice, bob)));

        List<Map<String, Object>> notices = awaitNotices(transferId, 2);
        assertThat(notices).extracting(row -> row.get("type"), row -> row.get("recipient_id"))
                .containsExactly(
                        tuple("TRANSFER_RECEIVED", bob),
                        tuple("TRANSFER_SENT", alice));
        Map<String, Object> sent = notices.get(1);
        assertThat(sent.get("message_id")).isEqualTo(messageId);
        assertThat(sent.get("transfer_type")).isEqualTo("INTERNAL");
        assertThat((BigDecimal) sent.get("amount")).isEqualByComparingTo("150.00");
        assertThat(sent.get("currency")).isEqualTo("USD");
        assertThat(sent.get("destination_account_masked")).isEqualTo("********6594");
        assertThat(sent.get("destination_bank_code")).isNull();
        assertThat(sent.get("rejection_reason")).isNull();
        assertThat(((Timestamp) sent.get("occurred_at")).toInstant())
                .isEqualTo(Instant.parse(TransferEvents.OCCURRED_AT));
        assertThat(inInbox(messageId)).isTrue();
    }

    @Test
    void transferBetweenOwnAccountsCreatesBothNoticesForTheSameCustomer() throws Exception {
        UUID transferId = UUID.randomUUID();
        String alice = customer();

        send(conforming(TransferEvents.internalCompleted(UUID.randomUUID(), transferId, alice, alice)));

        assertThat(awaitNotices(transferId, 2)).extracting(row -> row.get("type"))
                .containsExactly("TRANSFER_RECEIVED", "TRANSFER_SENT");
    }

    @Test
    void interbankCompletedOnlyNotifiesTheInitiator() throws Exception {
        UUID transferId = UUID.randomUUID();
        String alice = customer();

        RecordMetadata sent = send(conforming(TransferEvents.interbankCompleted(UUID.randomUUID(), transferId,
                alice)));
        awaitConsumed(sent);

        List<Map<String, Object>> notices = notices(transferId);
        assertThat(notices).singleElement().satisfies(notice -> {
            assertThat(notice.get("type")).isEqualTo("TRANSFER_SENT");
            assertThat(notice.get("recipient_id")).isEqualTo(alice);
            assertThat(notice.get("destination_bank_code")).isEqualTo("ACMEBK01");
        });
    }

    @Test
    void rejectedKeepsTheReasonCode() throws Exception {
        UUID transferId = UUID.randomUUID();

        send(conforming(TransferEvents.internalRejected(UUID.randomUUID(), transferId, customer(),
                "INSUFFICIENT_FUNDS")));

        assertThat(awaitNotices(transferId, 1)).singleElement().satisfies(notice -> {
            assertThat(notice.get("type")).isEqualTo("TRANSFER_REJECTED");
            assertThat(notice.get("rejection_reason")).isEqualTo("INSUFFICIENT_FUNDS");
        });
    }

    @Test
    void underReviewNotifiesTheInitiator() throws Exception {
        UUID transferId = UUID.randomUUID();
        String alice = customer();

        send(conforming(TransferEvents.underReview(UUID.randomUUID(), transferId, alice)));

        assertThat(awaitNotices(transferId, 1)).singleElement().satisfies(notice -> {
            assertThat(notice.get("type")).isEqualTo("TRANSFER_UNDER_REVIEW");
            assertThat(notice.get("recipient_id")).isEqualTo(alice);
        });
    }

    @Test
    void duplicateDeliveryIsDiscardedByTheInbox() throws Exception {
        UUID messageId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        String message = conforming(TransferEvents.internalCompleted(messageId, transferId, customer(), customer()));
        send(message);
        List<Map<String, Object>> first = awaitNotices(transferId, 2);

        awaitConsumed(send(message));

        assertThat(ids(notices(transferId))).isEqualTo(ids(first));
    }

    @Test
    void sameFactUnderAnotherMessageIdIsStoppedByTheUniqueConstraint() throws Exception {
        UUID transferId = UUID.randomUUID();
        String alice = customer();
        String bob = customer();
        send(conforming(TransferEvents.internalCompleted(UUID.randomUUID(), transferId, alice, bob)));
        List<Map<String, Object>> first = awaitNotices(transferId, 2);
        UUID republished = UUID.randomUUID();

        awaitConsumed(send(conforming(TransferEvents.internalCompleted(republished, transferId, alice, bob))));

        assertThat(inInbox(republished)).isTrue();
        assertThat(ids(notices(transferId))).isEqualTo(ids(first));
    }

    @Test
    void typesWithoutNoticeAreIgnored() throws Exception {
        UUID messageId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        String message = TransferEvents.edit(TransferEvents.underReview(messageId, transferId, customer()),
                node -> node.put("type", "TransferAccepted"));

        awaitConsumed(send(message));

        assertThat(inInbox(messageId)).isFalse();
        assertThat(notices(transferId)).isEmpty();
        assertThat(deadLetter(transferId)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"schemaVersion", "initiatorId", "destinationOwnerId", "fullAccountNumber"})
    void malformedMessagesGoToTheDeadLetterTopicWithoutRetries(String defect) throws Exception {
        UUID messageId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        String message = TransferEvents.edit(
                TransferEvents.internalCompleted(messageId, transferId, customer(), customer()), node -> {
                    ObjectNode payload = (ObjectNode) node.get("payload");
                    switch (defect) {
                        case "schemaVersion" -> node.put("schemaVersion", 2);
                        case "initiatorId" -> payload.remove("initiatorId");
                        case "destinationOwnerId" -> payload.remove("destinationOwnerId");
                        default -> payload.put("destinationAccountNumberMasked", "393962616594");
                    }
                });
        assertThat(MessageContracts.violations(message)).isNotEmpty();

        send(message);

        ConsumerRecord<String, String> deadLetter = awaitDeadLetter(transferId);
        assertThat(deadLetter.value()).isEqualTo(message);
        assertThat(header(deadLetter, "kafka_dlt-exception-cause-fqcn")).contains("MalformedMessageException");
        assertThat(inInbox(messageId)).isFalse();
        assertThat(notices(transferId)).isEmpty();
    }

    @Test
    void transientDatabaseFailuresAreRetried() throws Exception {
        UUID messageId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();

        try (FailingInbox ignored = new FailingInbox(messageId, 2)) {
            send(conforming(TransferEvents.underReview(messageId, transferId, customer())));

            awaitNotices(transferId, 1);
        }
        assertThat(inInbox(messageId)).isTrue();
        assertThat(deadLetter(transferId)).isEmpty();
    }

    @Test
    void persistentDatabaseFailuresEndInTheDeadLetterTopicWithNothingStored() throws Exception {
        UUID messageId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();

        try (FailingInbox ignored = new FailingInbox(messageId, Integer.MAX_VALUE)) {
            send(conforming(TransferEvents.internalCompleted(messageId, transferId, customer(), customer())));

            ConsumerRecord<String, String> deadLetter = awaitDeadLetter(transferId);
            assertThat(header(deadLetter, "kafka_dlt-exception-fqcn")).isNotEmpty();
        }
        assertThat(inInbox(messageId)).isFalse();
        assertThat(notices(transferId)).isEmpty();
    }

    private static List<Object> ids(List<Map<String, Object>> notices) {
        return notices.stream().map(notice -> notice.get("id")).toList();
    }

    private static String conforming(String message) {
        MessageContracts.assertConforms(message);
        return message;
    }

    private static String customer() {
        return "customer-" + UUID.randomUUID();
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        var header = record.headers().lastHeader(name);
        return header == null ? "" : new String(header.value(), StandardCharsets.UTF_8);
    }

    private final class FailingInbox implements AutoCloseable {

        private final String sequence;

        FailingInbox(UUID messageId, int failures) {
            sequence = "inbox_failures_" + messageId.toString().replace("-", "");
            jdbc.sql("CREATE SEQUENCE " + sequence).update();
            jdbc.sql("""
                    CREATE OR REPLACE FUNCTION fail_inbox_insert() RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        IF NEW.message_id = '%s' THEN
                            IF nextval('%s') <= %d THEN
                                RAISE EXCEPTION 'simulated database failure';
                            END IF;
                        END IF;
                        RETURN NEW;
                    END
                    $$
                    """.formatted(messageId, sequence, failures)).update();
            jdbc.sql("""
                    CREATE TRIGGER fail_inbox_insert BEFORE INSERT ON inbox_message
                    FOR EACH ROW EXECUTE FUNCTION fail_inbox_insert()
                    """).update();
        }

        @Override
        public void close() {
            jdbc.sql("DROP TRIGGER IF EXISTS fail_inbox_insert ON inbox_message").update();
            jdbc.sql("DROP FUNCTION IF EXISTS fail_inbox_insert()").update();
            jdbc.sql("DROP SEQUENCE IF EXISTS " + sequence).update();
        }
    }
}
