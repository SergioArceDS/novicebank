package com.novicebank.notification.client;

import com.novicebank.notification.notice.Recipient;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;

@Component
public class KeycloakDirectory {

    private final RestClient keycloak;
    private final KeycloakTokens tokens;
    private final KeycloakProperties properties;
    private final AddressCache cache;

    KeycloakDirectory(RestClient keycloakRestClient, KeycloakTokens tokens, KeycloakProperties properties,
                      Clock clock) {
        this.keycloak = keycloakRestClient;
        this.tokens = tokens;
        this.properties = properties;
        this.cache = new AddressCache(properties.addressCacheTtl(), clock);
    }

    public Recipient find(String recipientId) {
        return cache.get(recipientId).orElseGet(() -> {
            Recipient recipient = lookUp(recipientId);
            cache.put(recipientId, recipient);
            return recipient;
        });
    }

    static String describe(RestClientException e) {
        if (e instanceof HttpStatusCodeException status) {
            return "status " + status.getStatusCode().value();
        }
        return e.getClass().getSimpleName();
    }

    private Recipient lookUp(String recipientId) {
        try {
            return fetch(recipientId);
        } catch (HttpClientErrorException.Unauthorized e) {
            tokens.invalidate();
            try {
                return fetch(recipientId);
            } catch (RestClientException retry) {
                throw unavailable(retry);
            }
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    private Recipient fetch(String recipientId) {
        String token = tokens.current();
        try {
            KeycloakUser user = keycloak.get()
                    .uri("/admin/realms/{realm}/users/{id}", properties.realm(), recipientId)
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve()
                    .body(KeycloakUser.class);
            return toRecipient(user);
        } catch (HttpClientErrorException.NotFound e) {
            return new Recipient.Unreachable(Recipient.Reason.NOT_FOUND);
        }
    }

    private static Recipient toRecipient(@Nullable KeycloakUser user) {
        if (user == null) {
            throw new ExternalServiceException("Keycloak answered the user lookup without a body");
        }
        if (!Boolean.TRUE.equals(user.enabled())) {
            return new Recipient.Unreachable(Recipient.Reason.DISABLED);
        }
        if (user.email() == null || user.email().isBlank()) {
            return new Recipient.Unreachable(Recipient.Reason.NO_EMAIL);
        }
        return new Recipient.Reachable(user.email());
    }

    private static ExternalServiceException unavailable(RestClientException e) {
        return new ExternalServiceException("Keycloak did not answer the user lookup (" + describe(e) + ")");
    }

    private record KeycloakUser(@Nullable String email, @Nullable Boolean enabled) {

        @Override
        public String toString() {
            return "KeycloakUser[enabled=" + enabled + "]";
        }
    }
}
