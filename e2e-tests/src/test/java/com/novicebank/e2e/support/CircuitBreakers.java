package com.novicebank.e2e.support;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

public final class CircuitBreakers {

    public static final String ACCOUNT_SERVICE = "accountService";
    public static final String CLEARING_NETWORK = "clearingNetwork";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ServiceProcess service;
    private final HttpClient http = HttpClient.newHttpClient();

    CircuitBreakers(ServiceProcess service) {
        this.service = service;
    }

    public String state(String name) {
        HttpRequest request = HttpRequest.newBuilder(service.baseUrl().resolve("/actuator/circuitbreakers"))
                .header("Accept", "application/json").GET().build();
        try {
            String body = http.send(request, HttpResponse.BodyHandlers.ofString()).body();
            return JSON.readTree(body).get("circuitBreakers").get(name).get("state").asString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
