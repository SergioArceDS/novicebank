package com.novicebank.notification.client;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.locks.ReentrantLock;

@Component
class KeycloakTokens {

    private static final Duration EXPIRY_MARGIN = Duration.ofSeconds(30);

    private final RestClient keycloak;
    private final KeycloakProperties properties;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();
    private @Nullable Token cached;

    KeycloakTokens(RestClient keycloakRestClient, KeycloakProperties properties, Clock clock) {
        this.keycloak = keycloakRestClient;
        this.properties = properties;
        this.clock = clock;
    }

    String current() {
        lock.lock();
        try {
            Instant now = clock.instant();
            Token token = cached;
            if (token == null || !now.isBefore(token.expiresAt())) {
                token = request(now);
                cached = token;
            }
            return token.value();
        } finally {
            lock.unlock();
        }
    }

    void invalidate() {
        lock.lock();
        try {
            cached = null;
        } finally {
            lock.unlock();
        }
    }

    private Token request(Instant now) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", properties.clientId());
        form.add("client_secret", properties.clientSecret());
        TokenResponse response;
        try {
            response = keycloak.post()
                    .uri("/realms/{realm}/protocol/openid-connect/token", properties.realm())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(TokenResponse.class);
        } catch (RestClientException e) {
            throw new ExternalServiceException("Keycloak did not issue a token for notification-service ("
                    + KeycloakDirectory.describe(e) + ")");
        }
        if (response == null || response.accessToken() == null || response.expiresIn() <= 0) {
            throw new ExternalServiceException("Keycloak answered the token request without a usable token");
        }
        return new Token(response.accessToken(), now.plusSeconds(response.expiresIn()).minus(EXPIRY_MARGIN));
    }

    private record Token(String value, Instant expiresAt) {

        @Override
        public String toString() {
            return "Token[expiresAt=" + expiresAt + "]";
        }
    }

    private record TokenResponse(@JsonProperty("access_token") @Nullable String accessToken,
                                 @JsonProperty("expires_in") long expiresIn) {
    }
}
