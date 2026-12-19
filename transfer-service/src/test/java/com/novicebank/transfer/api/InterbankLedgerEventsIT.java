package com.novicebank.transfer.api;

import com.novicebank.transfer.api.support.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.sql.Timestamp;
import java.util.Map;
import java.util.UUID;

import static com.novicebank.transfer.api.support.ClearingNetworkStub.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@ExtendWith(OutputCaptureExtension.class)
class InterbankLedgerEventsIT extends ApiIntegrationTest {

    @Test
    void rf07_6_movesToFundsReservedWhenTheFundsAreReserved() {
        UUID id = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        network.onSubmit(id, status(503));

        sendLedgerEvent(fundsReservedEvent(UUID.randomUUID(), id));

        await().atMost(TIMEOUT).until(() -> statusOf(id).equals("FUNDS_RESERVED"));
        Map<String, Object> row = row(id);
        assertThat(((Timestamp) row.get("status_changed_at")).toInstant()).isEqualTo(POSTED_AT);
        assertThat(row.get("completed_at")).isNull();
        assertThat(hasPaymentInstruction(id)).isTrue();
    }

    @Test
    void rf07_13_completesACapturingTransferWhenTheFundsAreCaptured() {
        UUID id = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        forceStatus(id, "CAPTURING", null);

        sendLedgerEvent(fundsCapturedEvent(UUID.randomUUID(), id));

        await().atMost(TIMEOUT).until(() -> statusOf(id).equals("COMPLETED"));
        Map<String, Object> row = row(id);
        assertThat(((Timestamp) row.get("completed_at")).toInstant()).isEqualTo(POSTED_AT);
        assertThat(row.get("rejection_reason")).isNull();
    }

    @Test
    void rf07_13_rejectsAReleasingTransferWithTheReasonOfTheNetwork() {
        UUID id = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        forceStatus(id, "RELEASING", "BENEFICIARY_ACCOUNT_NOT_FOUND");

        sendLedgerEvent(fundsReleasedEvent(UUID.randomUUID(), id));

        await().atMost(TIMEOUT).until(() -> statusOf(id).equals("REJECTED"));
        Map<String, Object> row = row(id);
        assertThat(row.get("rejection_reason")).isEqualTo("BENEFICIARY_ACCOUNT_NOT_FOUND");
        assertThat(((Timestamp) row.get("completed_at")).toInstant()).isEqualTo(POSTED_AT);
    }

    @Test
    void ca07_4_rejectsTheTransferWhenTheReservationFailsAndForgetsTheExternalNumber() {
        UUID id = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");

        sendLedgerEvent(reservationRejectedEvent(UUID.randomUUID(), id, "INSUFFICIENT_FUNDS"));

        await().atMost(TIMEOUT).until(() -> statusOf(id).equals("REJECTED"));
        assertThat(row(id).get("rejection_reason")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(hasPaymentInstruction(id)).isFalse();
    }

    @Test
    void ignoresAnEventThatDoesNotFollowFromTheCurrentStatus(CapturedOutput output) {
        UUID pending = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        UUID capturing = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        forceStatus(capturing, "CAPTURING", null);

        sendLedgerEvent(fundsCapturedEvent(UUID.randomUUID(), pending));
        sendLedgerEvent(postedEvent(UUID.randomUUID(), pending));
        sendLedgerEvent(fundsReleasedEvent(UUID.randomUUID(), capturing));
        sendLedgerEvent(reservationRejectedEvent(UUID.randomUUID(), capturing, "INSUFFICIENT_FUNDS"));

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(output.getOut())
                .contains("Ignored a FUNDS_CAPTURED outcome for INTERBANK transfer " + pending + ", which is PENDING")
                .contains("Ignored a POSTED outcome for INTERBANK transfer " + pending + ", which is PENDING")
                .contains("Ignored a FUNDS_RELEASED outcome for INTERBANK transfer " + capturing
                        + ", which is CAPTURING")
                .contains("Ignored a REJECTED outcome for INTERBANK transfer " + capturing + ", which is CAPTURING"));
        assertThat(statusOf(pending)).isEqualTo("PENDING");
        assertThat(statusOf(capturing)).isEqualTo("CAPTURING");
        assertThat(hasPaymentInstruction(capturing)).isTrue();
    }

    @Test
    void ignoresAReservationForAnInternalTransfer(CapturedOutput output) {
        UUID id = createTransfer(newCustomer(), UUID.randomUUID(), "150.00");

        sendLedgerEvent(fundsReservedEvent(UUID.randomUUID(), id));

        await().atMost(TIMEOUT).until(() -> output.getOut()
                .contains("Ignored a FUNDS_RESERVED outcome for INTERNAL transfer " + id + ", which is PENDING"));
        assertThat(statusOf(id)).isEqualTo("PENDING");
    }

    @Test
    void discardsADuplicatedReservation(CapturedOutput output) {
        UUID id = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        network.onSubmit(id, status(503));
        UUID messageId = UUID.randomUUID();
        String event = fundsReservedEvent(messageId, id);

        sendLedgerEvent(event);
        await().atMost(TIMEOUT).until(() -> statusOf(id).equals("FUNDS_RESERVED"));
        sendLedgerEvent(event);

        await().atMost(TIMEOUT).until(() -> output.getOut().contains("Discarded duplicate message " + messageId));
        assertThat(statusOf(id)).isEqualTo("FUNDS_RESERVED");
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.sql("SELECT rejection_reason, status_changed_at, completed_at FROM transfer WHERE id = :id")
                .param("id", id).query().singleRow();
    }
}
