package com.novicebank.e2e.support;

import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;
import java.util.UUID;

public final class ClearingNetworkAdmin {

    private final URI baseUrl;

    ClearingNetworkAdmin(URI baseUrl) {
        this.baseUrl = baseUrl;
    }

    public void setOutage(boolean active) {
        HttpRequest request = HttpRequest.newBuilder(baseUrl.resolve("/admin/outage"))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString("{\"active\":" + active + "}"))
                .build();
        ApiSession.expect(ApiSession.send(request), 200);
    }

    public Optional<JsonNode> payment(UUID reference) {
        HttpResponse<String> response = ApiSession.send(
                HttpRequest.newBuilder(baseUrl.resolve("/admin/payments/" + reference)).GET().build());
        return response.statusCode() == 404 ? Optional.empty() : Optional.of(ApiSession.expect(response, 200));
    }
}
