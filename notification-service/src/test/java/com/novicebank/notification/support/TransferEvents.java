package com.novicebank.notification.support;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.UUID;
import java.util.function.Consumer;

public final class TransferEvents {

    public static final String OCCURRED_AT = "2026-12-20T10:15:00Z";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private TransferEvents() {
    }

    public static String internalCompleted(UUID messageId, UUID transferId, String initiator, String owner) {
        return envelope(messageId, "TransferCompleted", base(transferId, "INTERNAL", initiator)
                .put("destinationOwnerId", owner)
                .put("destinationAccountId", UUID.randomUUID().toString())
                .put("completedAt", OCCURRED_AT));
    }

    public static String interbankCompleted(UUID messageId, UUID transferId, String initiator) {
        return envelope(messageId, "TransferCompleted", interbank(transferId, initiator)
                .put("completedAt", OCCURRED_AT));
    }

    public static String interbankRejected(UUID messageId, UUID transferId, String initiator, String reason) {
        return envelope(messageId, "TransferRejected", interbank(transferId, initiator)
                .put("reason", reason)
                .put("rejectedAt", OCCURRED_AT));
    }

    public static String internalRejected(UUID messageId, UUID transferId, String initiator, String reason) {
        return envelope(messageId, "TransferRejected", base(transferId, "INTERNAL", initiator)
                .put("reason", reason)
                .put("rejectedAt", OCCURRED_AT));
    }

    public static String underReview(UUID messageId, UUID transferId, String initiator) {
        return envelope(messageId, "TransferUnderReview", interbank(transferId, initiator)
                .put("manualReviewSince", OCCURRED_AT));
    }

    public static String edit(String message, Consumer<ObjectNode> change) {
        ObjectNode node = (ObjectNode) JSON.readTree(message);
        change.accept(node);
        return node.toString();
    }

    private static ObjectNode interbank(UUID transferId, String initiator) {
        return base(transferId, "INTERBANK", initiator)
                .put("destinationAccountNumberMasked", "********1937")
                .put("destinationBankCode", "ACMEBK01")
                .put("amount", "250.00");
    }

    private static ObjectNode base(UUID transferId, String type, String initiator) {
        return JSON.createObjectNode()
                .put("transferId", transferId.toString())
                .put("type", type)
                .put("initiatorId", initiator)
                .put("sourceAccountId", UUID.randomUUID().toString())
                .put("destinationAccountNumberMasked", "********6594")
                .put("amount", "150.00")
                .put("currency", "USD");
    }

    private static String envelope(UUID messageId, String type, ObjectNode payload) {
        ObjectNode envelope = JSON.createObjectNode()
                .put("messageId", messageId.toString())
                .put("type", type)
                .put("schemaVersion", 1)
                .put("occurredAt", OCCURRED_AT);
        envelope.set("payload", payload);
        return envelope.toString();
    }
}
