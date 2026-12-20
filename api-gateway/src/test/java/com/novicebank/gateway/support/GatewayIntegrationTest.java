package com.novicebank.gateway.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "eureka.client.enabled=false",
        "management.tracing.export.otlp.enabled=false",
        "management.logging.export.otlp.enabled=false",
        "spring.http.clients.read-timeout=1s",
        "novicebank.gateway.cors.allowed-origins=https://app.novicebank.test",
        "novicebank.gateway.rate-limit.general.period=1h",
        "novicebank.gateway.rate-limit.transfer-creation.period=1h",
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=" + TestTokens.ISSUER
})
@AutoConfigureTracing
@Import({CapturedLogs.class, FrozenClock.class})
public abstract class GatewayIntegrationTest {

    protected static final String ALLOWED_ORIGIN = "https://app.novicebank.test";
    protected static final Duration UPSTREAM_TIMEOUT = Duration.ofSeconds(1);
    protected static final UpstreamStub ACCOUNT_SERVICE = new UpstreamStub();
    protected static final UpstreamStub TRANSFER_SERVICE = new UpstreamStub();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    protected final TestTokens tokens = TestTokens.instance();
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void registerUpstreams(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", TestTokens.instance()::jwkSetUri);
        registry.add("spring.cloud.discovery.client.simple.instances.account-service[0].uri",
                ACCOUNT_SERVICE::baseUrl);
        registry.add("spring.cloud.discovery.client.simple.instances.transfer-service[0].uri",
                TRANSFER_SERVICE::baseUrl);
    }

    @BeforeEach
    void resetUpstreams() {
        ACCOUNT_SERVICE.reset();
        TRANSFER_SERVICE.reset();
    }

    protected HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10));
    }

    protected HttpRequest.Builder authorized(String path) {
        return request(path).header("Authorization", "Bearer " + tokens.customer());
    }

    protected HttpResponse<String> send(HttpRequest.Builder request) {
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    protected static JsonNode json(HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
