package com.novicebank.e2e.support;

import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;

public final class Operator {

    private final ApiSession session;

    Operator(String username, String password, URI issuer, URI api) {
        this.session = new ApiSession(username, password, issuer, api);
    }

    public List<JsonNode> manualReviews() {
        return session.pages("/api/v1/manual-reviews?limit=100");
    }

    public HttpResponse<String> resolve(UUID transferId, String decision, String note, UUID idempotencyKey) {
        String body = "{\"decision\":\"" + decision + "\",\"note\":\"" + note + "\"}";
        return session.post("/api/v1/manual-reviews/" + transferId + "/resolution", body, idempotencyKey);
    }
}
