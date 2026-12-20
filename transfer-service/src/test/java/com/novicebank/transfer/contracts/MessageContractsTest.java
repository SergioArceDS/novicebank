package com.novicebank.transfer.contracts;

import com.novicebank.transfer.api.support.MessageContracts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

class MessageContractsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void acceptsTheDocumentedMessages() {
        assertThat(MessageContracts.violations(postInternalTransfer().toString())).isEmpty();
        assertThat(MessageContracts.violations(internalTransferPosted().toString())).isEmpty();
        assertThat(MessageContracts.violations(ledgerCommandRejected().toString())).isEmpty();
        assertThat(MessageContracts.violations(reserveFunds().toString())).isEmpty();
        assertThat(MessageContracts.violations(fundsReserved().toString())).isEmpty();
        assertThat(MessageContracts.violations(fundsCaptured().toString())).isEmpty();
        assertThat(MessageContracts.violations(fundsReleased().toString())).isEmpty();
        assertThat(MessageContracts.violations(internalTransferCompleted().toString())).isEmpty();
        assertThat(MessageContracts.violations(interbankTransferCompleted().toString())).isEmpty();
        assertThat(MessageContracts.violations(transferRejected().toString())).isEmpty();
        assertThat(MessageContracts.violations(interbankTransferRejected().toString())).isEmpty();
        assertThat(MessageContracts.violations(transferUnderReview().toString())).isEmpty();
    }

    @Test
    void acceptsUnknownOptionalFieldsBecauseConsumersIgnoreThem() {
        ObjectNode message = postInternalTransfer();
        payload(message).put("channel", "MOBILE");

        assertThat(MessageContracts.violations(message.toString())).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "destinationAccountNumber, ********8559",
            "destinationAccountNumber, 73190462855",
            "amount, 150.5",
            "amount, 0.00",
            "amount, -1.00",
            "currency, usd",
            "transferId, not-a-uuid",
            "initiatorId, ''"
    })
    void rejectsAnInvalidPostInternalTransferPayload(String field, String value) {
        ObjectNode message = postInternalTransfer();
        payload(message).put(field, value);

        assertThat(MessageContracts.violations(message.toString())).isNotEmpty();
    }

    @Test
    void rejectsAMissingRequiredField() {
        ObjectNode message = internalTransferPosted();
        payload(message).remove("postedAt");

        assertThat(MessageContracts.violations(message.toString())).isNotEmpty();
    }

    @Test
    void rejectsAnUnknownSchemaVersionAndALongDescription() {
        ObjectNode newerVersion = postInternalTransfer().put("schemaVersion", 2);
        ObjectNode longDescription = postInternalTransfer();
        payload(longDescription).put("description", "x".repeat(141));

        assertThat(MessageContracts.violations(newerVersion.toString())).isNotEmpty();
        assertThat(MessageContracts.violations(longDescription.toString())).isNotEmpty();
    }

    @Test
    void rejectsAReasonThatIsNotAnUppercaseCode() {
        ObjectNode message = ledgerCommandRejected();
        payload(message).put("reason", "insufficient funds");

        assertThat(MessageContracts.violations(message.toString())).isNotEmpty();
    }

    @Test
    void rejectsAnEnvelopeWithoutMessageId() {
        ObjectNode message = ledgerCommandRejected();
        message.remove("messageId");

        assertThat(MessageContracts.violations(message.toString())).isNotEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "destinationAccountNumberMasked, 731904628559",
            "destinationAccountNumberMasked, alice@novicebank.test",
            "type, WIRE",
            "initiatorId, ''"
    })
    void rejectsAnInvalidTransferCompletedPayload(String field, String value) {
        ObjectNode message = internalTransferCompleted();
        payload(message).put(field, value);

        assertThat(MessageContracts.violations(message.toString())).isNotEmpty();
    }

    @Test
    void requiresTheInternalRecipientOnlyInInternalTransfers() {
        ObjectNode internalWithoutOwner = internalTransferCompleted();
        payload(internalWithoutOwner).remove("destinationOwnerId");
        ObjectNode internalWithBank = internalTransferCompleted();
        payload(internalWithBank).put("destinationBankCode", "ACMEBK01");
        ObjectNode interbankWithoutBank = interbankTransferCompleted();
        payload(interbankWithoutBank).remove("destinationBankCode");
        ObjectNode interbankWithOwner = interbankTransferCompleted();
        payload(interbankWithOwner).put("destinationOwnerId", "a9b8c7d6-e5f4-4321-8fed-cba987654321");

        assertThat(MessageContracts.violations(internalWithoutOwner.toString())).isNotEmpty();
        assertThat(MessageContracts.violations(internalWithBank.toString())).isNotEmpty();
        assertThat(MessageContracts.violations(interbankWithoutBank.toString())).isNotEmpty();
        assertThat(MessageContracts.violations(interbankWithOwner.toString())).isNotEmpty();
    }

    @Test
    void requiresTheBankCodeOnlyInRejectedInterbankTransfers() {
        ObjectNode internalWithBank = transferRejected();
        payload(internalWithBank).put("destinationBankCode", "ACMEBK01");
        ObjectNode interbankWithoutBank = interbankTransferRejected();
        payload(interbankWithoutBank).remove("destinationBankCode");
        ObjectNode withoutReason = transferRejected();
        payload(withoutReason).remove("reason");

        assertThat(MessageContracts.violations(internalWithBank.toString())).isNotEmpty();
        assertThat(MessageContracts.violations(interbankWithoutBank.toString())).isNotEmpty();
        assertThat(MessageContracts.violations(withoutReason.toString())).isNotEmpty();
    }

    @Test
    void acceptsOnlyInterbankTransfersUnderReview() {
        ObjectNode internal = transferUnderReview();
        payload(internal).put("type", "INTERNAL");

        assertThat(MessageContracts.violations(internal.toString())).isNotEmpty();
    }

    private static ObjectNode postInternalTransfer() {
        return envelope("PostInternalTransfer", JSON.createObjectNode()
                .put("transferId", "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910")
                .put("initiatorId", "f1e2d3c4-b5a6-4978-8a9b-0c1d2e3f4a5b")
                .put("sourceAccountId", "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f")
                .put("destinationAccountNumber", "731904628559")
                .put("amount", "150.00")
                .put("currency", "USD")
                .put("description", "Dinner"));
    }

    private static ObjectNode internalTransferPosted() {
        return envelope("InternalTransferPosted", JSON.createObjectNode()
                .put("transferId", "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910")
                .put("ledgerTransactionId", "9b7a6c5d-4e3f-4a2b-8c1d-0e9f8a7b6c5d")
                .put("sourceAccountId", "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f")
                .put("sourceOwnerId", "f1e2d3c4-b5a6-4978-8a9b-0c1d2e3f4a5b")
                .put("destinationAccountId", "2b3c4d5e-6f7a-4b8c-9d0e-1f2a3b4c5d6e")
                .put("destinationOwnerId", "a9b8c7d6-e5f4-4321-8fed-cba987654321")
                .put("amount", "150.00")
                .put("currency", "USD")
                .put("postedAt", "2026-12-14T16:02:11.034Z"));
    }

    private static ObjectNode ledgerCommandRejected() {
        return envelope("LedgerCommandRejected", JSON.createObjectNode()
                .put("transferId", "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910")
                .put("commandType", "PostInternalTransfer")
                .put("reason", "INSUFFICIENT_FUNDS"));
    }

    private static ObjectNode reserveFunds() {
        return envelope("ReserveFunds", JSON.createObjectNode()
                .put("transferId", "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b")
                .put("initiatorId", "f1e2d3c4-b5a6-4978-8a9b-0c1d2e3f4a5b")
                .put("sourceAccountId", "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f")
                .put("amount", "250.00")
                .put("currency", "USD"));
    }

    private static ObjectNode fundsReserved() {
        return envelope("FundsReserved", JSON.createObjectNode()
                .put("transferId", "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b")
                .put("holdId", "3c4d5e6f-7a8b-4c9d-8e0f-1a2b3c4d5e6f")
                .put("sourceAccountId", "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f")
                .put("amount", "250.00")
                .put("currency", "USD")
                .put("reservedAt", "2026-12-20T10:15:00.204Z"));
    }

    private static ObjectNode fundsCaptured() {
        return envelope("FundsCaptured", JSON.createObjectNode()
                .put("transferId", "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b")
                .put("ledgerTransactionId", "9b7a6c5d-4e3f-4a2b-8c1d-0e9f8a7b6c5d")
                .put("sourceAccountId", "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f")
                .put("amount", "250.00")
                .put("currency", "USD")
                .put("postedAt", "2026-12-20T10:15:01.318Z"));
    }

    private static ObjectNode fundsReleased() {
        return envelope("FundsReleased", JSON.createObjectNode()
                .put("transferId", "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b")
                .put("releasedAt", "2026-12-20T10:15:01.318Z"));
    }

    private static ObjectNode internalTransferCompleted() {
        return envelope("TransferCompleted", JSON.createObjectNode()
                .put("transferId", "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910")
                .put("type", "INTERNAL")
                .put("initiatorId", "f1e2d3c4-b5a6-4978-8a9b-0c1d2e3f4a5b")
                .put("sourceAccountId", "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f")
                .put("destinationAccountNumberMasked", "********8559")
                .put("destinationOwnerId", "a9b8c7d6-e5f4-4321-8fed-cba987654321")
                .put("destinationAccountId", "2b3c4d5e-6f7a-4b8c-9d0e-1f2a3b4c5d6e")
                .put("amount", "150.00")
                .put("currency", "USD")
                .put("completedAt", "2026-12-14T16:02:11.034Z"));
    }

    private static ObjectNode interbankTransferCompleted() {
        return envelope("TransferCompleted", interbankIdentification()
                .put("completedAt", "2026-12-20T10:15:01.318Z"));
    }

    private static ObjectNode transferRejected() {
        return envelope("TransferRejected", JSON.createObjectNode()
                .put("transferId", "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910")
                .put("type", "INTERNAL")
                .put("initiatorId", "f1e2d3c4-b5a6-4978-8a9b-0c1d2e3f4a5b")
                .put("sourceAccountId", "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f")
                .put("destinationAccountNumberMasked", "********8559")
                .put("amount", "150.00")
                .put("currency", "USD")
                .put("reason", "INSUFFICIENT_FUNDS")
                .put("rejectedAt", "2026-12-14T16:02:11.034Z"));
    }

    private static ObjectNode interbankTransferRejected() {
        return envelope("TransferRejected", interbankIdentification()
                .put("reason", "ACCOUNT_NOT_FOUND")
                .put("rejectedAt", "2026-12-20T10:15:01.318Z"));
    }

    private static ObjectNode transferUnderReview() {
        return envelope("TransferUnderReview", interbankIdentification()
                .put("manualReviewSince", "2026-12-20T10:30:00.512Z"));
    }

    private static ObjectNode interbankIdentification() {
        return JSON.createObjectNode()
                .put("transferId", "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b")
                .put("type", "INTERBANK")
                .put("initiatorId", "f1e2d3c4-b5a6-4978-8a9b-0c1d2e3f4a5b")
                .put("sourceAccountId", "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f")
                .put("destinationAccountNumberMasked", "****1937")
                .put("destinationBankCode", "ACMEBK01")
                .put("amount", "250.00")
                .put("currency", "USD");
    }

    private static ObjectNode envelope(String type, ObjectNode payload) {
        ObjectNode envelope = JSON.createObjectNode()
                .put("messageId", "5f4e3d2c-1b0a-4987-8654-3210fedcba98")
                .put("type", type)
                .put("schemaVersion", 1)
                .put("occurredAt", "2026-12-14T16:02:10.512Z");
        envelope.set("payload", payload);
        return envelope;
    }

    private static ObjectNode payload(ObjectNode message) {
        return (ObjectNode) message.get("payload");
    }
}
