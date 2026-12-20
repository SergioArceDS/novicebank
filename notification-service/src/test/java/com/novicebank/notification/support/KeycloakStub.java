package com.novicebank.notification.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public final class KeycloakStub implements AutoCloseable {

    public static final String CLIENT_SECRET = "stub-secret";

    private static final String REALM = "novicebank";
    private static final String TOKEN_PATH = "/realms/" + REALM + "/protocol/openid-connect/token";
    private static final String USERS_PATH = "/admin/realms/" + REALM + "/users/";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Map<String, User> users = new ConcurrentHashMap<>();
    private final Set<String> unavailable = ConcurrentHashMap.newKeySet();
    private final Map<String, AtomicInteger> lookups = new ConcurrentHashMap<>();
    private final AtomicInteger tokensIssued = new AtomicInteger();
    private volatile @Nullable String validToken;

    public KeycloakStub() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(executor);
        server.createContext(TOKEN_PATH, this::token);
        server.createContext(USERS_PATH, this::user);
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void addUser(String id, @Nullable String email, boolean enabled) {
        users.put(id, new User(email, enabled));
    }

    public void makeUnavailable(String id) {
        unavailable.add(id);
    }

    public void makeAvailable(String id) {
        unavailable.remove(id);
    }

    public void revokeTokens() {
        validToken = null;
    }

    public int tokensIssued() {
        return tokensIssued.get();
    }

    public int lookups(String id) {
        return lookups.getOrDefault(id, new AtomicInteger()).get();
    }

    @Override
    public void close() {
        server.stop(0);
        executor.close();
    }

    private void token(HttpExchange exchange) throws IOException {
        String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (!"POST".equals(exchange.getRequestMethod()) || !form.contains("grant_type=client_credentials")
                || !form.contains("client_id=notification-service")
                || !form.contains("client_secret=" + CLIENT_SECRET)) {
            respond(exchange, 401, "{\"error\":\"unauthorized_client\"}");
            return;
        }
        String token = "token-" + tokensIssued.incrementAndGet();
        validToken = token;
        respond(exchange, 200, JSON.createObjectNode()
                .put("access_token", token)
                .put("expires_in", 300)
                .put("token_type", "Bearer")
                .toString());
    }

    private void user(HttpExchange exchange) throws IOException {
        String id = URLDecoder.decode(exchange.getRequestURI().getRawPath().substring(USERS_PATH.length()),
                StandardCharsets.UTF_8);
        lookups.computeIfAbsent(id, ignored -> new AtomicInteger()).incrementAndGet();
        if (unavailable.contains(id)) {
            respond(exchange, 503, "{}");
            return;
        }
        String token = validToken;
        if (token == null || !("Bearer " + token).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
            respond(exchange, 401, "{\"error\":\"HTTP 401 Unauthorized\"}");
            return;
        }
        User user = users.get(id);
        if (user == null) {
            respond(exchange, 404, "{\"error\":\"User not found\"}");
            return;
        }
        ObjectNode body = JSON.createObjectNode().put("id", id).put("username", id).put("enabled", user.enabled());
        if (user.email() != null) {
            body.put("email", user.email());
        }
        respond(exchange, 200, body.toString());
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private record User(@Nullable String email, boolean enabled) {
    }
}
