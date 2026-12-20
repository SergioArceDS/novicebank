package com.novicebank.transfer.api;

import com.novicebank.transfer.api.support.ApiIntegrationTest;
import com.novicebank.transfer.api.support.MessageContracts;
import com.novicebank.transfer.api.support.TestInfrastructure;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import static com.novicebank.transfer.api.support.ClearingNetworkStub.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class TransferEventsIT extends ApiIntegrationTest {

    @Test
    void rf10_1_announcesACompletedInternalTransferWithTheCreditedAccount() {
        String alice = newCustomer();
        UUID sourceAccountId = UUID.randomUUID();
        UUID id = createTransfer(alice, sourceAccountId, "150.00");
        String posted = postedEvent(UUID.randomUUID(), id);

        sendLedgerEvent(posted);

        JsonNode payload = awaitEvent(id, "TransferCompleted");
        JsonNode credited = json(posted).get("payload");
        assertThat(payload.get("transferId").asString()).isEqualTo(id.toString());
        assertThat(payload.get("type").asString()).isEqualTo("INTERNAL");
        assertThat(payload.get("initiatorId").asString()).isEqualTo(alice);
        assertThat(payload.get("sourceAccountId").asString()).isEqualTo(sourceAccountId.toString());
        assertThat(payload.get("destinationAccountNumberMasked").asString()).isEqualTo(MASKED_DESTINATION);
        assertThat(payload.get("destinationOwnerId").asString())
                .isEqualTo(credited.get("destinationOwnerId").asString());
        assertThat(payload.get("destinationAccountId").asString())
                .isEqualTo(credited.get("destinationAccountId").asString());
        assertThat(payload.has("destinationBankCode")).isFalse();
        assertThat(payload.get("amount").asString()).isEqualTo("150.00");
        assertThat(payload.get("currency").asString()).isEqualTo("USD");
        assertThat(payload.get("completedAt").asString()).isEqualTo(POSTED_AT.toString());
    }

    @Test
    void rf10_2_announcesARejectedInternalTransferWithItsReason() {
        UUID id = rejectedTransfer(newCustomer(), "INSUFFICIENT_FUNDS");

        JsonNode payload = awaitEvent(id, "TransferRejected");
        assertThat(payload.get("type").asString()).isEqualTo("INTERNAL");
        assertThat(payload.get("reason").asString()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(payload.get("rejectedAt").asString()).isEqualTo(POSTED_AT.toString());
        assertThat(payload.has("destinationBankCode")).isFalse();
    }

    @Test
    void rf10_1_announcesACompletedInterbankTransferWithTheBankCodeAndNoInternalRecipient() {
        UUID id = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        forceStatus(id, "CAPTURING", null);

        sendLedgerEvent(fundsCapturedEvent(UUID.randomUUID(), id));

        JsonNode payload = awaitEvent(id, "TransferCompleted");
        assertThat(payload.get("type").asString()).isEqualTo("INTERBANK");
        assertThat(payload.get("destinationBankCode").asString()).isEqualTo(BANK_CODE);
        assertThat(payload.get("destinationAccountNumberMasked").asString()).isEqualTo(MASKED_EXTERNAL_DESTINATION);
        assertThat(payload.has("destinationOwnerId")).isFalse();
        assertThat(payload.has("destinationAccountId")).isFalse();
    }

    @Test
    void rf10_2_announcesARejectedInterbankTransferOnceItsFundsAreReleased() {
        UUID id = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        forceStatus(id, "RELEASING", "BENEFICIARY_ACCOUNT_NOT_FOUND");

        sendLedgerEvent(fundsReleasedEvent(UUID.randomUUID(), id));

        JsonNode payload = awaitEvent(id, "TransferRejected");
        assertThat(payload.get("reason").asString()).isEqualTo("BENEFICIARY_ACCOUNT_NOT_FOUND");
        assertThat(payload.get("destinationBankCode").asString()).isEqualTo(BANK_CODE);
    }

    @Test
    void rf10_4_neverPublishesTheFullDestinationAccountNumber() {
        UUID internal = completedTransfer(newCustomer());
        UUID interbank = createInterbankTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        forceStatus(interbank, "CAPTURING", null);
        sendLedgerEvent(fundsCapturedEvent(UUID.randomUUID(), interbank));

        awaitEvent(internal, "TransferCompleted");
        awaitEvent(interbank, "TransferCompleted");
        assertThat(command(internal, "TransferCompleted")).doesNotContain(DESTINATION).doesNotContain("@");
        assertThat(command(interbank, "TransferCompleted")).doesNotContain(EXTERNAL_DESTINATION).doesNotContain("@");
    }

    @Test
    void publishesTheEventsToTheirTopicKeyedByTransfer() {
        Consumer<String, String> events = subscribedTo(TestInfrastructure.TRANSFER_EVENTS);
        try (events) {
            UUID id = completedTransfer(newCustomer());

            ConsumerRecord<String, String> record = awaitRecord(events, id.toString(), "TransferCompleted");

            MessageContracts.assertConforms(record.value());
            assertThat(new String(record.headers().lastHeader("type").value(), StandardCharsets.UTF_8))
                    .isEqualTo("TransferCompleted");
        }
    }

    @Test
    void announcesNothingForAnIntermediateStatusNorForADuplicatedLedgerEvent() {
        UUID reserved = reservedInterbankTransfer(status(503));
        UUID completed = createTransfer(newCustomer(), UUID.randomUUID(), "150.00");
        String posted = postedEvent(UUID.randomUUID(), completed);

        sendLedgerEvent(posted);
        awaitEvent(completed, "TransferCompleted");
        sendLedgerEvent(posted);
        awaitStatus(reserved, "FUNDS_RESERVED");

        await().pollDelay(Duration.ofSeconds(1)).atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(eventTypes(reserved)).isEmpty();
            assertThat(eventTypes(completed)).containsExactly("TransferCompleted");
        });
    }

    private JsonNode awaitEvent(UUID transferId, String type) {
        await().atMost(TIMEOUT).until(() -> eventTypes(transferId).contains(type));
        String event = command(transferId, type);
        MessageContracts.assertConforms(event);
        return json(event).get("payload");
    }
}
