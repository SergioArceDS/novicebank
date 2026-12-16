package com.novicebank.account.infrastructure.in.web;

import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

@Component
class CursorCodec {

    private static final String SEQUENCE = "s";
    private static final int MAX_CURSOR_LENGTH = 64;

    private final JsonMapper jsonMapper;

    CursorCodec(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    String encode(long sequence) {
        byte[] json = jsonMapper.writeValueAsBytes(Map.of(SEQUENCE, sequence));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
    }

    long decode(String cursor) {
        if (cursor.length() > MAX_CURSOR_LENGTH) {
            throw new InvalidCursorException();
        }
        try {
            JsonNode node = jsonMapper.readTree(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
            JsonNode sequence = node.get(SEQUENCE);
            if (!node.isObject() || node.size() != 1 || sequence == null || !sequence.isIntegralNumber()
                    || !sequence.canConvertToLong() || sequence.asLong() < 1) {
                throw new InvalidCursorException();
            }
            return sequence.asLong();
        } catch (IllegalArgumentException | JacksonException e) {
            throw new InvalidCursorException();
        }
    }
}
