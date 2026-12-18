package com.novicebank.gateway.support;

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
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

public final class UpstreamStub {

    public record RecordedRequest(String method, String pathAndQuery, Map<String, String> headers, String body) {

        public String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }
    }

    private record Reply(int status, Map<String, String> headers, String body, Duration delay) {
    }

    private final HttpServer server;
    private final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();
    private volatile Reply reply;

    public UpstreamStub() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::handle);
        server.start();
        reset();
    }

    public String baseUrl() {
        return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
    }

    public List<RecordedRequest> requests() {
        return List.copyOf(requests);
    }

    public RecordedRequest singleRequest() {
        List<RecordedRequest> received = requests();
        if (received.size() != 1) {
            throw new AssertionError("Expected exactly one upstream request but got " + received.size());
        }
        return received.getFirst();
    }

    public void reset() {
        requests.clear();
        respond(200, Map.of("Content-Type", "application/json"), "{\"items\":[]}");
    }

    public void respond(int status, Map<String, String> headers, String body) {
        reply = new Reply(status, headers, body, Duration.ZERO);
    }

    public void respondAfter(Duration delay) {
        reply = new Reply(200, Map.of("Content-Type", "application/json"), "{}", delay);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Map<String, String> headers = exchange.getRequestHeaders().entrySet().stream()
                    .collect(Collectors.toMap(entry -> entry.getKey().toLowerCase(Locale.ROOT),
                            entry -> String.join(",", entry.getValue()), (first, second) -> first + "," + second));
            String query = exchange.getRequestURI().getRawQuery();
            String pathAndQuery = exchange.getRequestURI().getRawPath() + (query == null ? "" : "?" + query);
            requests.add(new RecordedRequest(exchange.getRequestMethod(), pathAndQuery, headers, body));

            Reply current = reply;
            if (!current.delay().isZero()) {
                Thread.sleep(current.delay());
            }
            current.headers().forEach((name, value) -> exchange.getResponseHeaders().add(name, value));
            byte[] bytes = current.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(current.status(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(bytes);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException ignoredBecauseTheGatewayClosedTheConnection) {
        }
    }
}
