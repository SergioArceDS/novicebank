package com.novicebank.notification.messaging;

import com.novicebank.notification.notice.TransferEvent;
import com.novicebank.notification.notice.TransferFact;
import com.novicebank.notification.notice.TransferType;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.UUID;

@Component
class TransferEventReader {

    private static final int SCHEMA_VERSION = 1;

    private final JsonMapper jsonMapper;

    TransferEventReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    Optional<TransferEvent> read(@Nullable String value) {
        JsonNode envelope = parse(value);
        String type = text(envelope, "type");
        if (!isKnown(type)) {
            return Optional.empty();
        }
        if (envelope.path("schemaVersion").asInt(-1) != SCHEMA_VERSION) {
            throw new MalformedMessageException("Unsupported schema version for " + type);
        }
        UUID messageId = uuid(envelope, "messageId");
        JsonNode payload = envelope.path("payload");
        try {
            return Optional.of(switch (type) {
                case TransferEvent.Completed.TYPE -> new TransferEvent.Completed(messageId,
                        fact(payload, "completedAt"), text(payload, "initiatorId"),
                        optionalText(payload, "destinationOwnerId"));
                case TransferEvent.Rejected.TYPE -> new TransferEvent.Rejected(messageId,
                        fact(payload, "rejectedAt"), text(payload, "initiatorId"), text(payload, "reason"));
                case TransferEvent.UnderReview.TYPE -> new TransferEvent.UnderReview(messageId,
                        fact(payload, "manualReviewSince"), text(payload, "initiatorId"));
                default -> throw new IllegalStateException("Unexpected event type " + type);
            });
        } catch (IllegalArgumentException e) {
            throw new MalformedMessageException(type + " is not valid: " + e.getMessage());
        }
    }

    private static boolean isKnown(String type) {
        return TransferEvent.Completed.TYPE.equals(type) || TransferEvent.Rejected.TYPE.equals(type)
                || TransferEvent.UnderReview.TYPE.equals(type);
    }

    private static TransferFact fact(JsonNode payload, String occurredAtField) {
        return new TransferFact(
                uuid(payload, "transferId"),
                transferType(payload),
                amount(payload),
                text(payload, "currency"),
                text(payload, "destinationAccountNumberMasked"),
                optionalText(payload, "destinationBankCode"),
                instant(payload, occurredAtField));
    }

    private JsonNode parse(@Nullable String value) {
        if (value == null) {
            throw new MalformedMessageException("The message has no value");
        }
        try {
            JsonNode node = jsonMapper.readTree(value);
            if (!node.isObject()) {
                throw new MalformedMessageException("The message is not a JSON object");
            }
            return node;
        } catch (JacksonException e) {
            throw new MalformedMessageException("The message is not valid JSON");
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isString() || value.asString().isBlank()) {
            throw new MalformedMessageException("Missing field " + field);
        }
        return value.asString();
    }

    private static @Nullable String optionalText(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        return text(node, field);
    }

    private static UUID uuid(JsonNode node, String field) {
        try {
            return UUID.fromString(text(node, field));
        } catch (IllegalArgumentException e) {
            throw new MalformedMessageException("Field " + field + " is not a UUID");
        }
    }

    private static TransferType transferType(JsonNode payload) {
        try {
            return TransferType.valueOf(text(payload, "type"));
        } catch (IllegalArgumentException e) {
            throw new MalformedMessageException("Field type is not a transfer type");
        }
    }

    private static BigDecimal amount(JsonNode payload) {
        try {
            return new BigDecimal(text(payload, "amount"));
        } catch (NumberFormatException e) {
            throw new MalformedMessageException("Field amount is not a decimal number");
        }
    }

    private static Instant instant(JsonNode node, String field) {
        try {
            return Instant.parse(text(node, field));
        } catch (DateTimeParseException e) {
            throw new MalformedMessageException("Field " + field + " is not an instant");
        }
    }
}
