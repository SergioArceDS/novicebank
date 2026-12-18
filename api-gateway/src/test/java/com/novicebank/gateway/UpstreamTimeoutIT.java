package com.novicebank.gateway;

import com.novicebank.gateway.support.GatewayIntegrationTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class UpstreamTimeoutIT extends GatewayIntegrationTest {

    @Test
    void answersGatewayTimeoutAndDoesNotRetryTheCommand() {
        TRANSFER_SERVICE.respondAfter(UPSTREAM_TIMEOUT.plusSeconds(2));
        Instant start = Instant.now();

        HttpResponse<String> response = send(authorized("/api/v1/transfers")
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString("{}")));

        Duration elapsed = Duration.between(start, Instant.now());
        assertThat(response.statusCode()).isEqualTo(504);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        JsonNode problem = json(response);
        assertThat(problem.get("code").asString()).isEqualTo("GATEWAY_TIMEOUT");
        assertThat(problem.get("type").asString()).isEqualTo("urn:novicebank:problem:gateway-timeout");
        assertThat(problem.get("instance").asString()).isEqualTo("/api/v1/transfers");
        assertThat(problem.get("traceId").asString()).matches("[0-9a-f]{32}");
        assertThat(elapsed).isLessThan(UPSTREAM_TIMEOUT.plusSeconds(2));
        assertThat(TRANSFER_SERVICE.requests()).hasSize(1);
    }
}
