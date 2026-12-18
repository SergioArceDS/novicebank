package com.novicebank.e2e.support;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.StreamSupport;

public final class ServiceRegistry {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final URI baseUrl;
    private final HttpClient http = HttpClient.newHttpClient();

    ServiceRegistry(URI baseUrl) {
        this.baseUrl = baseUrl;
    }

    public Optional<JsonNode> instance(String application, ServiceProcess service) {
        HttpResponse<String> response = get("/eureka/apps/" + application);
        if (response.statusCode() != 200) {
            return Optional.empty();
        }
        JsonNode instances = JSON.readTree(response.body()).get("application").get("instance");
        return StreamSupport.stream(instances.spliterator(), false)
                .filter(instance -> instance.get("port").get("$").asInt() == service.baseUrl().getPort())
                .findFirst();
    }

    public boolean isUp(String application, ServiceProcess service) {
        return isUpSince(application, service, Instant.EPOCH);
    }

    public boolean isUpSince(String application, ServiceProcess service, Instant since) {
        return instance(application, service)
                .filter(instance -> "UP".equals(instance.get("status").asString()))
                .map(instance -> instance.get("leaseInfo").get("registrationTimestamp").asLong())
                .filter(registeredAt -> registeredAt >= since.toEpochMilli())
                .isPresent();
    }

    private HttpResponse<String> get(String path) {
        HttpRequest request = HttpRequest.newBuilder(baseUrl.resolve(path)).header("Accept", "application/json")
                .GET().build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
