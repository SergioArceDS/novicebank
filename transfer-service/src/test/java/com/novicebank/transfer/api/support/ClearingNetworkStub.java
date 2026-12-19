package com.novicebank.transfer.api.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ClearingNetworkStub {

    public record Delivery(String method, UUID reference, String body, String traceparent) {
    }

    @FunctionalInterface
    public interface Reply {
        void send(HttpExchange exchange, UUID reference) throws IOException, InterruptedException;
    }

    private static final ClearingNetworkStub INSTANCE = new ClearingNetworkStub();
    private static final String PAYMENTS = "/payments";
    private static final Pattern REFERENCE = Pattern.compile("\"reference\"\\s*:\\s*\"([0-9a-f-]{36})\"");

    private final HttpServer server;
    private final List<Delivery> deliveries = new CopyOnWriteArrayList<>();
    private final Map<UUID, Deque<Reply>> submitReplies = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Reply>> queryReplies = new ConcurrentHashMap<>();

    private ClearingNetworkStub() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext(PAYMENTS, this::dispatch);
        server.start();
    }

    public static ClearingNetworkStub instance() {
        return INSTANCE;
    }

    public String baseUrl() {
        return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
    }

    public void reset() {
        deliveries.clear();
        submitReplies.clear();
        queryReplies.clear();
    }

    public void onSubmit(UUID reference, Reply... replies) {
        submitReplies.put(reference, new ArrayDeque<>(List.of(replies)));
    }

    public void onQuery(UUID reference, Reply... replies) {
        queryReplies.put(reference, new ArrayDeque<>(List.of(replies)));
    }

    public List<Delivery> deliveries(UUID reference) {
        return deliveries.stream().filter(delivery -> delivery.reference().equals(reference)).toList();
    }

    public long submissions(UUID reference) {
        return deliveries(reference).stream().filter(delivery -> delivery.method().equals("POST")).count();
    }

    public long queries(UUID reference) {
        return deliveries(reference).stream().filter(delivery -> delivery.method().equals("GET")).count();
    }

    public static Reply accepted() {
        return (exchange, reference) -> respond(exchange, 200, result(reference, "ACCEPTED", null));
    }

    public static Reply rejected(String reason) {
        return (exchange, reference) -> respond(exchange, 200, result(reference, "REJECTED", reason));
    }

    public static Reply processing() {
        return (exchange, reference) -> respond(exchange, 202, "{\"reference\":\"" + reference
                + "\",\"status\":\"PROCESSING\"}");
    }

    public static Reply notFound() {
        return (exchange, reference) -> respond(exchange, 404, "{\"code\":\"PAYMENT_NOT_FOUND\"}");
    }

    public static Reply status(int status) {
        return (exchange, reference) -> respond(exchange, status, "{\"code\":\"NETWORK_UNAVAILABLE\"}");
    }

    public static Reply after(Duration delay, Reply reply) {
        return (exchange, reference) -> {
            Thread.sleep(delay);
            reply.send(exchange, reference);
        };
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        boolean submit = exchange.getRequestMethod().equals("POST");
        UUID reference = submit ? referenceIn(body) : referenceInPath(exchange.getRequestURI().getPath());
        String traceparent = exchange.getRequestHeaders().getFirst("traceparent");
        deliveries.add(new Delivery(exchange.getRequestMethod(), reference, body,
                traceparent == null ? "" : traceparent));
        Reply reply = next(submit ? submitReplies : queryReplies, reference, submit ? accepted() : notFound());
        try {
            reply.send(exchange, reference);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
            exchange.close();
        }
    }

    private static Reply next(Map<UUID, Deque<Reply>> replies, UUID reference, Reply fallback) {
        Deque<Reply> queue = replies.get(reference);
        if (queue == null) {
            return fallback;
        }
        synchronized (queue) {
            return queue.size() > 1 ? queue.poll() : queue.peek();
        }
    }

    private static UUID referenceIn(String body) {
        Matcher matcher = REFERENCE.matcher(body);
        if (!matcher.find()) {
            throw new IllegalArgumentException("A payment without reference reached the network stub");
        }
        return UUID.fromString(matcher.group(1));
    }

    private static UUID referenceInPath(String path) {
        return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    }

    private static String result(UUID reference, String status, String reason) {
        return "{\"reference\":\"" + reference + "\",\"status\":\"" + status + "\""
                + (reason == null ? "" : ",\"reason\":\"" + reason + "\"")
                + ",\"processedAt\":\"2026-12-20T10:15:01Z\"}";
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
