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
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class AccountServiceStub {

    public record RecordedRequest(String method, String path, String authorization, String body) {
    }

    @FunctionalInterface
    private interface Behaviour {
        void handle(HttpExchange exchange) throws IOException, InterruptedException;
    }

    private static final AccountServiceStub INSTANCE = new AccountServiceStub();

    private final HttpServer server;
    private final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();
    private volatile Behaviour behaviour;

    private AccountServiceStub() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::dispatch);
        server.start();
        respondEligible();
    }

    public static AccountServiceStub instance() {
        return INSTANCE;
    }

    public String baseUrl() {
        return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
    }

    public List<RecordedRequest> requests() {
        return List.copyOf(requests);
    }

    public void reset() {
        requests.clear();
        respondEligible();
    }

    public void respondEligible() {
        behaviour = exchange -> respond(exchange, 200, "{\"eligible\":true}");
    }

    public void respondRejected(String reason) {
        behaviour = exchange -> respond(exchange, 200, "{\"eligible\":false,\"reason\":\"" + reason + "\"}");
    }

    public void respondWithStatus(int status) {
        behaviour = exchange -> respond(exchange, status, "{\"code\":\"INTERNAL_ERROR\"}");
    }

    public void respondEligibleAfter(Duration delay) {
        behaviour = exchange -> {
            Thread.sleep(delay);
            respond(exchange, 200, "{\"eligible\":true}");
        };
    }

    public void dropConnections() {
        behaviour = HttpExchange::close;
    }

    public void failNextRequestWith(int status) {
        onlyForTheNextRequest(exchange -> respond(exchange, status, "{\"code\":\"INTERNAL_ERROR\"}"));
    }

    public void dropNextConnection() {
        onlyForTheNextRequest(HttpExchange::close);
    }

    public void failEveryOtherRequestWith(int status) {
        Behaviour otherwise = behaviour;
        AtomicInteger received = new AtomicInteger();
        behaviour = exchange -> {
            if (received.getAndIncrement() % 2 == 0) {
                respond(exchange, status, "{\"code\":\"INTERNAL_ERROR\"}");
            } else {
                otherwise.handle(exchange);
            }
        };
    }

    private void onlyForTheNextRequest(Behaviour once) {
        Behaviour afterwards = behaviour;
        AtomicBoolean used = new AtomicBoolean();
        behaviour = exchange -> {
            if (used.compareAndSet(false, true)) {
                once.handle(exchange);
            } else {
                afterwards.handle(exchange);
            }
        };
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        requests.add(new RecordedRequest(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                authorization == null ? "" : authorization, body));
        try {
            behaviour.handle(exchange);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
            exchange.close();
        }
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
