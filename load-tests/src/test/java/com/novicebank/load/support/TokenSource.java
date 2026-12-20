package com.novicebank.load.support;

import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class TokenSource implements AutoCloseable {

    private static final Duration REFRESH_EVERY = Duration.ofSeconds(60);

    private final LoadSettings settings;
    private final List<String> usernames;
    private final Map<String, String> tokens = new ConcurrentHashMap<>();
    private final ScheduledExecutorService refresher = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "token-refresher");
        thread.setDaemon(true);
        return thread;
    });

    private TokenSource(LoadSettings settings, List<String> usernames) {
        this.settings = settings;
        this.usernames = usernames;
    }

    public static TokenSource start(LoadSettings settings, List<String> usernames) {
        TokenSource source = new TokenSource(settings, usernames);
        source.refreshAll();
        source.refresher.scheduleAtFixedRate(source::refreshAllQuietly,
                REFRESH_EVERY.toSeconds(), REFRESH_EVERY.toSeconds(), TimeUnit.SECONDS);
        return source;
    }

    public String bearer(String username) {
        String token = tokens.get(username);
        if (token == null) {
            throw new IllegalArgumentException("No token for " + username);
        }
        return "Bearer " + token;
    }

    @Override
    public void close() {
        refresher.shutdownNow();
    }

    private void refreshAllQuietly() {
        try {
            refreshAll();
        } catch (RuntimeException e) {
            System.err.println("Token refresh failed, keeping the previous tokens: " + e.getClass().getSimpleName());
        }
    }

    private void refreshAll() {
        usernames.forEach(username -> tokens.put(username, requestToken(username)));
    }

    private String requestToken(String username) {
        String form = "grant_type=password&client_id=novicebank-cli"
                + "&username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(settings.password(), StandardCharsets.UTF_8);
        HttpResponse<String> response = SetupHttp.send(HttpRequest.newBuilder(
                        URI.create(settings.issuer() + "/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Keycloak did not issue a token for " + username
                    + " (status " + response.statusCode() + ")");
        }
        JsonNode body = SetupHttp.json(response);
        return body.get("access_token").asString();
    }
}
