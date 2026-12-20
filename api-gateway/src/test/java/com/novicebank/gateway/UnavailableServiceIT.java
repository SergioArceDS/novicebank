package com.novicebank.gateway;

import com.novicebank.gateway.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "eureka.client.enabled=false",
        "management.tracing.export.otlp.enabled=false",
        "management.logging.export.otlp.enabled=false",
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=" + TestTokens.ISSUER
})
class UnavailableServiceIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void registerUnreachableAccountService(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", TestTokens.instance()::jwkSetUri);
        registry.add("spring.cloud.discovery.client.simple.instances.account-service[0].uri",
                () -> "http://127.0.0.1:" + closedPort());
    }

    @Test
    void answersServiceUnavailableWhenTheOnlyInstanceRefusesConnections() throws Exception {
        HttpResponse<String> response = get("/api/v1/accounts");

        assertServiceUnavailable(response, "/api/v1/accounts");
    }

    @Test
    void answersServiceUnavailableWhenNoInstanceIsRegistered() throws Exception {
        HttpResponse<String> response = get("/api/v1/transfers");

        assertServiceUnavailable(response, "/api/v1/transfers");
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("Authorization", "Bearer " + TestTokens.instance().customer())
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static void assertServiceUnavailable(HttpResponse<String> response, String path) {
        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        JsonNode problem = JSON.readTree(response.body());
        assertThat(problem.get("code").asString()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(problem.get("instance").asString()).isEqualTo(path);
    }

    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
