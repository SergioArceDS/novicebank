package com.novicebank.gateway;

import com.novicebank.gateway.support.GatewayIntegrationTest;
import com.novicebank.gateway.support.UpstreamStub.RecordedRequest;
import org.junit.jupiter.api.Test;

import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RoutingIT extends GatewayIntegrationTest {

    @Test
    void routesAccountRequestsToAccountServiceWithTheCallersToken() {
        String token = tokens.customer();

        HttpResponse<String> response = send(request("/api/v1/accounts").header("Authorization", "Bearer " + token));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"items\":[]}");
        RecordedRequest upstream = ACCOUNT_SERVICE.singleRequest();
        assertThat(upstream.method()).isEqualTo("GET");
        assertThat(upstream.pathAndQuery()).isEqualTo("/api/v1/accounts");
        assertThat(upstream.header("Authorization")).isEqualTo("Bearer " + token);
        assertThat(TRANSFER_SERVICE.requests()).isEmpty();
    }

    @Test
    void keepsNestedPathsAndQueryStringsUnchanged() {
        String path = "/api/v1/accounts/" + UUID.randomUUID() + "/entries?limit=20&cursor=eyJzIjoxMjB9";

        HttpResponse<String> response = send(authorized(path));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(ACCOUNT_SERVICE.singleRequest().pathAndQuery()).isEqualTo(path);
    }

    @Test
    void routesTransferCommandsWithTheirBodyAndHeaders() {
        String location = "/api/v1/transfers/" + UUID.randomUUID();
        TRANSFER_SERVICE.respond(202, Map.of("Location", location, "Content-Type", "application/json"),
                "{\"status\":\"PENDING\"}");
        String body = "{\"sourceAccountId\":\"" + UUID.randomUUID() + "\",\"amount\":\"150.00\"}";
        String idempotencyKey = UUID.randomUUID().toString();

        HttpResponse<String> response = send(authorized("/api/v1/transfers")
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", idempotencyKey)
                .POST(BodyPublishers.ofString(body)));

        assertThat(response.statusCode()).isEqualTo(202);
        assertThat(response.headers().firstValue("Location")).hasValue(location);
        assertThat(response.body()).isEqualTo("{\"status\":\"PENDING\"}");
        RecordedRequest upstream = TRANSFER_SERVICE.singleRequest();
        assertThat(upstream.method()).isEqualTo("POST");
        assertThat(upstream.pathAndQuery()).isEqualTo("/api/v1/transfers");
        assertThat(upstream.body()).isEqualTo(body);
        assertThat(upstream.header("Idempotency-Key")).isEqualTo(idempotencyKey);
        assertThat(upstream.header("Content-Type")).startsWith("application/json");
        assertThat(ACCOUNT_SERVICE.requests()).isEmpty();
    }

    @Test
    void routesManualReviewRequestsToTransferService() {
        String path = "/api/v1/manual-reviews/" + UUID.randomUUID() + "/resolution";
        String body = "{\"decision\":\"DISCARD\",\"note\":\"ACME never credited it.\"}";

        HttpResponse<String> list = send(authorized("/api/v1/manual-reviews?limit=20"));
        TRANSFER_SERVICE.respond(202, Map.of("Content-Type", "application/json"), "{\"status\":\"RELEASING\"}");
        HttpResponse<String> resolution = send(authorized(path)
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(BodyPublishers.ofString(body)));

        assertThat(list.statusCode()).isEqualTo(200);
        assertThat(resolution.statusCode()).isEqualTo(202);
        assertThat(TRANSFER_SERVICE.requests()).extracting(RecordedRequest::pathAndQuery)
                .containsExactly("/api/v1/manual-reviews?limit=20", path);
        assertThat(TRANSFER_SERVICE.requests().getLast().body()).isEqualTo(body);
        assertThat(ACCOUNT_SERVICE.requests()).isEmpty();
    }

    @Test
    void returnsServiceErrorsUnchanged() {
        String problem = "{\"status\":422,\"code\":\"INSUFFICIENT_FUNDS\"}";
        TRANSFER_SERVICE.respond(422, Map.of("Content-Type", "application/problem+json"), problem);

        HttpResponse<String> response = send(authorized("/api/v1/transfers")
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString("{}")));

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(response.body()).isEqualTo(problem);
    }

    @Test
    void propagatesTheTraceContextToTheService() {
        send(authorized("/api/v1/accounts"));

        assertThat(ACCOUNT_SERVICE.singleRequest().header("traceparent"))
                .matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");
    }

    @Test
    void doesNotExposeTheInternalEligibilityCheck() {
        HttpResponse<String> response = send(authorized("/api/v1/transfer-eligibility-checks")
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString("{}")));

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(json(response).get("code").asString()).isEqualTo("NOT_FOUND");
        assertThat(ACCOUNT_SERVICE.requests()).isEmpty();
        assertThat(TRANSFER_SERVICE.requests()).isEmpty();
    }

    @Test
    void answersNotFoundWithProblemDetailsForUnknownApiPaths() {
        HttpResponse<String> response = send(authorized("/api/v1/unknown"));

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(json(response).get("type").asString()).isEqualTo("urn:novicebank:problem:not-found");
        assertThat(json(response).get("instance").asString()).isEqualTo("/api/v1/unknown");
    }

    @Test
    void exposesHealthWithoutTokenButNoOtherActuatorEndpoint() {
        assertThat(send(request("/actuator/health/readiness")).statusCode()).isEqualTo(200);
        assertThat(send(authorized("/actuator/env")).statusCode()).isEqualTo(403);
        assertThat(send(authorized("/actuator/gateway/routes")).statusCode()).isEqualTo(403);
    }
}
