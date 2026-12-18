package com.novicebank.gateway;

import com.novicebank.gateway.support.GatewayIntegrationTest;
import org.junit.jupiter.api.Test;

import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

class CorsIT extends GatewayIntegrationTest {

    @Test
    void answersPreflightForAnAllowedOriginWithoutCallingTheService() {
        HttpResponse<String> response = send(preflight(ALLOWED_ORIGIN));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).hasValue(ALLOWED_ORIGIN);
        assertThat(response.headers().firstValue("Access-Control-Allow-Methods")).hasValueSatisfying(
                methods -> assertThat(methods).contains("POST"));
        assertThat(response.headers().firstValue("Access-Control-Allow-Headers")).hasValueSatisfying(
                headers -> assertThat(headers.toLowerCase()).contains("authorization", "idempotency-key"));
        assertThat(TRANSFER_SERVICE.requests()).isEmpty();
    }

    @Test
    void rejectsPreflightFromAnotherOrigin() {
        HttpResponse<String> response = send(preflight("https://attacker.example"));

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        assertThat(TRANSFER_SERVICE.requests()).isEmpty();
    }

    @Test
    void letsTheBrowserReadTheLocationOfAnAcceptedTransfer() {
        HttpResponse<String> response = send(authorized("/api/v1/accounts").header("Origin", ALLOWED_ORIGIN));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).hasValue(ALLOWED_ORIGIN);
        assertThat(response.headers().firstValue("Access-Control-Expose-Headers")).hasValueSatisfying(
                headers -> assertThat(headers).contains("Location", "Idempotent-Replayed"));
    }

    private HttpRequest.Builder preflight(String origin) {
        return request("/api/v1/transfers")
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type,idempotency-key")
                .method("OPTIONS", BodyPublishers.noBody());
    }
}
