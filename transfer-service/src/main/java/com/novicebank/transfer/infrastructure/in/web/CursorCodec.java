package com.novicebank.transfer.infrastructure.in.web;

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

@Component
class CursorCodec {

    private static final String CREATED_AT = "t";
    private static final String ID = "i";
    private static final int MAX_CURSOR_LENGTH = 128;

    private final JsonMapper jsonMapper;

    CursorCodec(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    String encode(TransferPosition position) {
        byte[] json = jsonMapper.writeValueAsBytes(
                Map.of(CREATED_AT, position.createdAt().toString(), ID, position.id().toString()));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
    }

    TransferPosition decode(String cursor) {
        if (cursor.length() > MAX_CURSOR_LENGTH) {
            throw new InvalidCursorException();
        }
        try {
            JsonNode node = jsonMapper.readTree(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
            JsonNode createdAt = node.get(CREATED_AT);
            JsonNode id = node.get(ID);
            if (!node.isObject() || node.size() != 2 || createdAt == null || !createdAt.isString()
                    || id == null || !id.isString()) {
                throw new InvalidCursorException();
            }
            return new TransferPosition(Instant.parse(createdAt.asString()), UUID.fromString(id.asString()));
        } catch (IllegalArgumentException | DateTimeException | JacksonException e) {
            throw new InvalidCursorException();
        }
    }
}
