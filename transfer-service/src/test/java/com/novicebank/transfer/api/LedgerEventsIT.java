package com.novicebank.transfer.api;

import com.novicebank.transfer.api.support.ApiIntegrationTest;
import com.novicebank.transfer.api.support.TestInfrastructure;
import org.apache.kafka.clients.consumer.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@ExtendWith(OutputCaptureExtension.class)
class LedgerEventsIT extends ApiIntegrationTest {

    @Test
    void rf05_7_completesATransferWhenItIsPosted() {
        UUID id = createTransfer(newCustomer(), UUID.randomUUID(), "150.00");

        sendLedgerEvent(postedEvent(UUID.randomUUID(), id));

        await().atMost(TIMEOUT).until(() -> statusOf(id).equals("COMPLETED"));
        assertThat(jdbc.sql("SELECT completed_at FROM transfer WHERE id = :id").param("id", id)
                .query(OffsetDateTime.class).single().toInstant()).isEqualTo(POSTED_AT);
        assertThat(row(id).get("rejection_reason")).isNull();
    }

    @Test
    void rf05_8_rejectsATransferWithTheReasonOfTheLedger() {
        UUID id = createTransfer(newCustomer(), UUID.randomUUID(), "150.00");

        sendLedgerEvent(rejectedEvent(UUID.randomUUID(), id, "INSUFFICIENT_FUNDS"));

        await().atMost(TIMEOUT).until(() -> statusOf(id).equals("REJECTED"));
        Map<String, Object> row = row(id);
        assertThat(row.get("rejection_reason")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(row.get("completed_at")).isNotNull();
    }

    @Test
    void discardsADuplicatedEvent(CapturedOutput output) {
        UUID id = createTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        UUID messageId = UUID.randomUUID();
        String event = postedEvent(messageId, id);

        sendLedgerEvent(event);
        await().atMost(TIMEOUT).until(() -> statusOf(id).equals("COMPLETED"));
        sendLedgerEvent(event);

        await().atMost(TIMEOUT).until(() -> output.getOut().contains("Discarded duplicate message " + messageId));
        assertThat(jdbc.sql("SELECT count(*) FROM inbox_message WHERE message_id = :id").param("id", messageId)
                .query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    void rf05_9_ignoresALateEventForATransferInAFinalState(CapturedOutput output) {
        UUID id = createTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        sendLedgerEvent(postedEvent(UUID.randomUUID(), id));
        await().atMost(TIMEOUT).until(() -> statusOf(id).equals("COMPLETED"));

        sendLedgerEvent(rejectedEvent(UUID.randomUUID(), id, "INSUFFICIENT_FUNDS"));

        await().atMost(TIMEOUT).until(() -> output.getOut()
                .contains("Ignored a REJECTED outcome for INTERNAL transfer " + id + ", which is COMPLETED"));
        assertThat(statusOf(id)).isEqualTo("COMPLETED");
        assertThat(row(id).get("rejection_reason")).isNull();
    }

    @Test
    void ignoresAnEventForAnUnknownTransfer(CapturedOutput output) {
        UUID unknown = UUID.randomUUID();

        sendLedgerEvent(postedEvent(UUID.randomUUID(), unknown));

        await().atMost(TIMEOUT).until(() -> output.getOut()
                .contains("Ignored a POSTED outcome for unknown transfer " + unknown));
    }

    @Test
    void sendsMalformedEventsToTheDeadLetterTopicWithoutRetrying(CapturedOutput output) {
        Consumer<String, String> deadLetters = subscribedTo(TestInfrastructure.LEDGER_EVENTS_DLT);
        try (deadLetters) {
            String notJson = UUID.randomUUID().toString();
            String unknownType = UUID.randomUUID().toString();
            String event = ledgerEvent(UUID.randomUUID(), "FundsTeleported", UUID.fromString(unknownType), null);

            kafka.send(TestInfrastructure.LEDGER_EVENTS, notJson, "{not json");
            kafka.send(TestInfrastructure.LEDGER_EVENTS, unknownType, event);

            assertThat(awaitRecord(deadLetters, notJson).value()).isEqualTo("{not json");
            assertThat(awaitRecord(deadLetters, unknownType).value()).isEqualTo(event);
            assertThat(output.getOut()).doesNotContain("will be retried");
        }
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.sql("SELECT rejection_reason, completed_at FROM transfer WHERE id = :id").param("id", id)
                .query().singleRow();
    }
}
