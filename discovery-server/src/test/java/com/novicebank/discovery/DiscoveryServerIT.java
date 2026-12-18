package com.novicebank.discovery;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class DiscoveryServerIT {

    private static final String APP = "SAMPLE-SERVICE";
    private static final String INSTANCE_ID = "localhost:sample-service:9999";

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Test
    void reportsReadiness() throws Exception {
        HttpResponse<String> response = get("/actuator/health/readiness");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"UP\"");
    }

    @Test
    void registersAnInstanceAndListsIt() throws Exception {
        HttpResponse<String> registration = http.send(HttpRequest.newBuilder(uri("/eureka/apps/" + APP))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(instance()))
                .build(), HttpResponse.BodyHandlers.ofString());

        assertThat(registration.statusCode()).isEqualTo(204);
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            HttpResponse<String> application = get("/eureka/apps/" + APP);
            assertThat(application.statusCode()).isEqualTo(200);
            assertThat(application.body()).contains(INSTANCE_ID).contains("\"UP\"");
        });
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(uri(path)).header("Accept", "application/json").GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static String instance() {
        return """
                {"instance": {
                  "instanceId": "%s",
                  "hostName": "localhost",
                  "app": "%s",
                  "ipAddr": "127.0.0.1",
                  "vipAddress": "sample-service",
                  "status": "UP",
                  "port": {"$": 9999, "@enabled": "true"},
                  "dataCenterInfo": {
                    "@class": "com.netflix.appinfo.InstanceInfo$DefaultDataCenterInfo",
                    "name": "MyOwn"
                  }
                }}
                """.formatted(INSTANCE_ID, APP);
    }
}
