package com.novicebank.e2e.support;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

public final class Customer {

    private static final Set<String> ISSUED_ACCOUNT_NUMBERS = ConcurrentHashMap.newKeySet();
    private static final Set<String> ISSUED_TOKENS = ConcurrentHashMap.newKeySet();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .executor(Executors.newVirtualThreadPerTaskExecutor())
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final Duration TOKEN_REFRESH_MARGIN = Duration.ofSeconds(60);

    private final String username;
    private final String password;
    private final URI issuer;
    private final URI accounts;
    private final URI transfers;
    private String token;
    private Instant tokenExpiresAt = Instant.EPOCH;

    Customer(String username, String password, URI issuer, URI accountService, URI transferService) {
        this.username = username;
        this.password = password;
        this.issuer = issuer;
        this.accounts = accountService;
        this.transfers = transferService;
    }

    public static Set<String> issuedAccountNumbers() {
        return Set.copyOf(ISSUED_ACCOUNT_NUMBERS);
    }

    public static Set<String> issuedTokens() {
        return Set.copyOf(ISSUED_TOKENS);
    }

    public UUID openAccount() {
        HttpResponse<String> response = post(accounts, "/api/v1/accounts", "{\"currency\":\"USD\"}", UUID.randomUUID());
        return UUID.fromString(expect(response, 201).get("id").asString());
    }

    public UUID openAccountWith(String amount) {
        UUID account = openAccount();
        expect(post(accounts, "/api/v1/accounts/" + account + "/demo-deposits",
                "{\"amount\":\"" + amount + "\",\"currency\":\"USD\"}", UUID.randomUUID()), 200);
        return account;
    }

    public JsonNode account(UUID accountId) {
        return expect(get(accounts, "/api/v1/accounts/" + accountId), 200);
    }

    public String balanceOf(UUID accountId) {
        return account(accountId).get("balance").asString();
    }

    public String numberOf(UUID accountId) {
        String number = account(accountId).get("number").asString();
        ISSUED_ACCOUNT_NUMBERS.add(number);
        return number;
    }

    public List<JsonNode> entries(UUID accountId) {
        return pages(accounts, "/api/v1/accounts/" + accountId + "/entries?limit=100");
    }

    public HttpResponse<String> transfer(UUID sourceAccountId, String destination, String amount, UUID idempotencyKey) {
        String body = "{\"sourceAccountId\":\"" + sourceAccountId + "\",\"destinationAccountNumber\":\"" + destination
                + "\",\"amount\":\"" + amount + "\",\"currency\":\"USD\"}";
        return post(transfers, "/api/v1/transfers", body, idempotencyKey);
    }

    public HttpResponse<String> getTransfer(UUID transferId) {
        return get(transfers, "/api/v1/transfers/" + transferId);
    }

    public HttpResponse<String> getLocation(String location) {
        return get(transfers, location);
    }

    public List<JsonNode> transfers(String query) {
        return pages(transfers, "/api/v1/transfers?limit=100" + (query.isEmpty() ? "" : "&" + query));
    }

    public static JsonNode json(HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private List<JsonNode> pages(URI service, String firstPage) {
        List<JsonNode> items = new ArrayList<>();
        String next = firstPage;
        while (next != null) {
            JsonNode page = expect(get(service, next), 200);
            page.get("items").forEach(items::add);
            next = page.has("nextCursor")
                    ? firstPage + "&cursor=" + URLEncoder.encode(page.get("nextCursor").asString(), StandardCharsets.UTF_8)
                    : null;
        }
        return items;
    }

    private HttpResponse<String> get(URI service, String path) {
        return send(HttpRequest.newBuilder(service.resolve(path))
                .header("Authorization", "Bearer " + token())
                .GET()
                .build());
    }

    private HttpResponse<String> post(URI service, String path, String body, UUID idempotencyKey) {
        return send(HttpRequest.newBuilder(service.resolve(path))
                .header("Authorization", "Bearer " + token())
                .header("Idempotency-Key", idempotencyKey.toString())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build());
    }

    private synchronized String token() {
        if (Instant.now().isAfter(tokenExpiresAt.minus(TOKEN_REFRESH_MARGIN))) {
            String form = "grant_type=password&client_id=novicebank-cli"
                    + "&username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                    + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8);
            HttpResponse<String> response = send(HttpRequest.newBuilder(
                            URI.create(issuer + "/protocol/openid-connect/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form))
                    .build());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Keycloak did not issue a token for " + username);
            }
            JsonNode tokens = json(response);
            token = tokens.get("access_token").asString();
            tokenExpiresAt = Instant.now().plusSeconds(tokens.get("expires_in").asLong());
            ISSUED_TOKENS.add(token);
        }
        return token;
    }

    private static JsonNode expect(HttpResponse<String> response, int status) {
        if (response.statusCode() != status) {
            throw new IllegalStateException("Expected " + status + " from " + response.request().method() + " "
                    + response.uri().getPath() + " but got " + response.statusCode() + ": " + response.body());
        }
        return json(response);
    }

    private static HttpResponse<String> send(HttpRequest request) {
        try {
            return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
