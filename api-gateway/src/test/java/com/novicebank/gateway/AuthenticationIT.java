package com.novicebank.gateway;

import com.novicebank.gateway.support.GatewayIntegrationTest;
import com.novicebank.gateway.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AuthenticationIT extends GatewayIntegrationTest {

    @Test
    void rejectsRequestsWithoutTokenBeforeReachingAnyService() {
        HttpResponse<String> response = send(request("/api/v1/accounts"));

        assertUnauthenticated(response);
        assertThat(response.headers().firstValue("WWW-Authenticate")).hasValueSatisfying(
                value -> assertThat(value).startsWith("Bearer"));
        assertThat(ACCOUNT_SERVICE.requests()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidTokens")
    void rejectsTokensThatFailValidation(String reason, String token) {
        HttpResponse<String> response = send(request("/api/v1/transfers")
                .header("Authorization", "Bearer " + token));

        assertUnauthenticated(response);
        assertThat(TRANSFER_SERVICE.requests()).isEmpty();
    }

    static Stream<Arguments> invalidTokens() {
        TestTokens tokens = TestTokens.instance();
        return Stream.of(
                Arguments.of("issued for another audience", tokens.forAudience("another-api")),
                Arguments.of("expired", tokens.expired()),
                Arguments.of("signed by an unknown key", tokens.signedByUnknownKey()),
                Arguments.of("not a JWT", "not-a-jwt"));
    }

    private static void assertUnauthenticated(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        JsonNode problem = json(response);
        assertThat(problem.get("code").asString()).isEqualTo("UNAUTHENTICATED");
        assertThat(problem.get("type").asString()).isEqualTo("urn:novicebank:problem:unauthenticated");
    }
}
