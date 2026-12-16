package com.novicebank.account.infrastructure.in.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class CursorCodecTest {

    private final CursorCodec codec = new CursorCodec(JsonMapper.builder().build());

    @Test
    void encodesTheSequenceAsUrlSafeBase64Json() {
        assertThat(codec.encode(2)).isEqualTo("eyJzIjoyfQ");
        assertThat(codec.decode("eyJzIjoyfQ")).isEqualTo(2);
    }

    @Test
    void roundTripsLargeSequences() {
        assertThat(codec.decode(codec.encode(9_000_000_000L))).isEqualTo(9_000_000_000L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-base64!", "", "bm90LWpzb24", "eyJzIjowfQ", "eyJzIjotMX0", "eyJzIjoiMiJ9",
            "eyJzIjoxLjV9", "eyJzIjoyLCJ4IjoxfQ", "WzJd"})
    void rejectsTamperedCursors(String cursor) {
        assertThatExceptionOfType(InvalidCursorException.class).isThrownBy(() -> codec.decode(cursor));
    }

    @Test
    void rejectsOversizedCursors() {
        String huge = Base64.getUrlEncoder().encodeToString(("{\"s\":" + "1".repeat(100) + "}")
                .getBytes(StandardCharsets.UTF_8));

        assertThatExceptionOfType(InvalidCursorException.class).isThrownBy(() -> codec.decode(huge));
    }
}
