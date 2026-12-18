package com.novicebank.gateway.security;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CorsPropertiesTest {

    @Test
    void allowsNoOriginWhenNothingIsConfigured() {
        assertThat(new CorsProperties(null).allowedOrigins()).isEmpty();
        assertThat(new CorsProperties(List.of("")).allowedOrigins()).isEmpty();
    }

    @Test
    void ignoresBlankEntriesAndSurroundingSpaces() {
        CorsProperties properties = new CorsProperties(List.of(" https://app.example ", " ", "https://admin.example"));

        assertThat(properties.allowedOrigins()).containsExactly("https://app.example", "https://admin.example");
    }
}
