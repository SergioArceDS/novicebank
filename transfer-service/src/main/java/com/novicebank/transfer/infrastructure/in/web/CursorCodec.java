package com.novicebank.transfer.infrastructure.in.web;

import com.novicebank.transfer.application.port.in.ManualReviewPosition;
import com.novicebank.transfer.application.port.in.TransferPosition;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

@Component
class CursorCodec {

    private static final String INSTANT = "t";
    private static final String ID = "i";
    private static final int MAX_CURSOR_LENGTH = 128;

    private final JsonMapper jsonMapper;

    CursorCodec(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    String encode(TransferPosition position) {
        return encode(position.createdAt(), position.id());
    }

    String encode(ManualReviewPosition position) {
        return encode(position.manualReviewSince(), position.transferId());
    }

    TransferPosition decodeTransferPosition(String cursor) {
        return decode(cursor, TransferPosition::new);
    }

    ManualReviewPosition decodeManualReviewPosition(String cursor) {
        return decode(cursor, ManualReviewPosition::new);
    }

    private String encode(Instant at, UUID id) {
        byte[] json = jsonMapper.writeValueAsBytes(Map.of(INSTANT, at.toString(), ID, id.toString()));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
    }

    private <T> T decode(String cursor, BiFunction<Instant, UUID, T> position) {
        if (cursor.length() > MAX_CURSOR_LENGTH) {
            throw new InvalidCursorException();
        }
        try {
            JsonNode node = jsonMapper.readTree(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
            JsonNode instant = node.get(INSTANT);
            JsonNode id = node.get(ID);
            if (!node.isObject() || node.size() != 2 || instant == null || !instant.isString()
                    || id == null || !id.isString()) {
                throw new InvalidCursorException();
            }
            return position.apply(Instant.parse(instant.asString()), UUID.fromString(id.asString()));
        } catch (IllegalArgumentException | DateTimeException | JacksonException e) {
            throw new InvalidCursorException();
        }
    }
}
