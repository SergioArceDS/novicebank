package com.novicebank.gateway;

import com.novicebank.gateway.support.TestTokens;
import com.novicebank.gateway.support.UpstreamStub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "eureka.client.enabled=false",
        "management.tracing.export.otlp.enabled=false",
        "management.logging.export.otlp.enabled=false",
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=" + TestTokens.ISSUER
})
class InstanceFailoverIT {

    private static final UpstreamStub HEALTHY_ACCOUNT_INSTANCE = new UpstreamStub();
    private static final UpstreamStub HEALTHY_TRANSFER_INSTANCE = new UpstreamStub();
    private static final int REQUESTS = 10;

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void registerOneHealthyAndOneDeadInstancePerService(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", TestTokens.instance()::jwkSetUri);
        registry.add("spring.cloud.discovery.client.simple.instances.account-service[0].uri",
                HEALTHY_ACCOUNT_INSTANCE::baseUrl);
        registry.add("spring.cloud.discovery.client.simple.instances.account-service[1].uri",
                () -> "http://127.0.0.1:" + closedPort());
        registry.add("spring.cloud.discovery.client.simple.instances.transfer-service[0].uri",
                HEALTHY_TRANSFER_INSTANCE::baseUrl);
        registry.add("spring.cloud.discovery.client.simple.instances.transfer-service[1].uri",
                () -> "http://127.0.0.1:" + closedPort());
    }

    @BeforeEach
    void resetInstances() {
        HEALTHY_ACCOUNT_INSTANCE.reset();
        HEALTHY_TRANSFER_INSTANCE.reset();
    }

    @Test
    void servesEveryQueryFromTheHealthyInstanceWhileADeadOneIsStillRegistered() throws Exception {
        List<Integer> statuses = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            statuses.add(send(request("/api/v1/accounts").GET()).statusCode());
        }

        assertThat(statuses).containsOnly(200);
        assertThat(HEALTHY_ACCOUNT_INSTANCE.requests()).hasSize(REQUESTS);
    }

    @Test
    void neverRepeatsACommandThatHitTheDeadInstance() throws Exception {
        List<Integer> statuses = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            statuses.add(send(request("/api/v1/transfers")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{}"))).statusCode());
        }

        long refused = statuses.stream().filter(status -> status == 503).count();
        assertThat(statuses).containsOnly(200, 503);
        assertThat(refused).isEqualTo(REQUESTS / 2);
        assertThat(HEALTHY_TRANSFER_INSTANCE.requests()).hasSize(REQUESTS / 2);
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + TestTokens.instance().customer());
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
