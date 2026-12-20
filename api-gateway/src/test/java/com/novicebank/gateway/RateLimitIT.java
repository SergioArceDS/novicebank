package com.novicebank.gateway;

import com.novicebank.gateway.support.GatewayIntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitIT extends GatewayIntegrationTest {

    private static final int GENERAL_CAPACITY = 120;
    private static final int TRANSFER_CREATION_CAPACITY = 10;
    private static final String TRANSFER_BODY = "{\"amount\":\"1.00\"}";

    @Autowired
    private MeterRegistry meters;

    @Test
    void rejectsTransferCreationBeyondTheStricterLimitWithProblemDetailsAndRetryAfter() {
        String token = tokens.customer();
        double rejectedBefore = rejections("transfer-creation");

        List<Integer> accepted = IntStream.range(0, TRANSFER_CREATION_CAPACITY)
                .mapToObj(ignored -> send(createTransfer(token)).statusCode()).toList();
        HttpResponse<String> rejected = send(createTransfer(token));

        assertThat(accepted).containsOnly(200);
        assertThat(rejected.statusCode()).isEqualTo(429);
        assertThat(rejected.headers().firstValue("Retry-After")).hasValue("360");
        assertThat(rejected.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        JsonNode problem = json(rejected);
        assertThat(problem.get("type").asString()).isEqualTo("urn:novicebank:problem:too-many-requests");
        assertThat(problem.get("status").asInt()).isEqualTo(429);
        assertThat(problem.get("code").asString()).isEqualTo("TOO_MANY_REQUESTS");
        assertThat(problem.get("detail").asString()).isEqualTo("Too many requests. Try again in 360 seconds.");
        assertThat(problem.get("instance").asString()).isEqualTo("/api/v1/transfers");
        assertThat(problem.get("traceId").asString()).isNotBlank();
        assertThat(TRANSFER_SERVICE.requests()).hasSize(TRANSFER_CREATION_CAPACITY);
        assertThat(rejections("transfer-creation")).isEqualTo(rejectedBefore + 1);
    }

    @Test
    void keepsOtherRequestsAndOtherCustomersOutOfTheTransferCreationLimit() {
        String token = tokens.customer();
        IntStream.rangeClosed(0, TRANSFER_CREATION_CAPACITY).forEach(ignored -> send(createTransfer(token)));

        HttpResponse<String> query = send(withToken("/api/v1/transfers/2b0f1c8e-0000-4000-8000-000000000000",
                token));
        HttpResponse<String> otherCustomer = send(createTransfer(tokens.customer()));

        assertThat(query.statusCode()).isEqualTo(200);
        assertThat(otherCustomer.statusCode()).isEqualTo(200);
    }

    @Test
    void rejectsAnyRouteBeyondTheGeneralLimitPerCustomer() {
        String token = tokens.customer();
        double rejectedBefore = rejections("general");

        List<Integer> accepted = IntStream.range(0, GENERAL_CAPACITY)
                .mapToObj(ignored -> send(withToken("/api/v1/accounts", token)).statusCode()).toList();
        HttpResponse<String> rejected = send(withToken("/api/v1/accounts", token));
        HttpResponse<String> otherRoute = send(withToken("/api/v1/transfers", token));
        HttpResponse<String> otherCustomer = send(authorized("/api/v1/accounts"));

        assertThat(accepted).containsOnly(200);
        assertThat(rejected.statusCode()).isEqualTo(429);
        assertThat(rejected.headers().firstValue("Retry-After")).hasValue("30");
        assertThat(json(rejected).get("code").asString()).isEqualTo("TOO_MANY_REQUESTS");
        assertThat(otherRoute.statusCode()).isEqualTo(429);
        assertThat(otherCustomer.statusCode()).isEqualTo(200);
        assertThat(ACCOUNT_SERVICE.requests()).hasSize(GENERAL_CAPACITY + 1);
        assertThat(TRANSFER_SERVICE.requests()).isEmpty();
        assertThat(rejections("general")).isEqualTo(rejectedBefore + 2);
    }

    private double rejections(String limit) {
        return meters.get("gateway.rate_limit.rejected").tag("limit", limit).counter().count();
    }

    private HttpRequest.Builder createTransfer(String token) {
        return withToken("/api/v1/transfers", token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(TRANSFER_BODY));
    }

    private HttpRequest.Builder withToken(String path, String token) {
        return request(path).header("Authorization", "Bearer " + token);
    }
}
