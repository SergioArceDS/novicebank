package com.novicebank.gateway;

import com.novicebank.gateway.support.GatewayIntegrationTest;
import com.novicebank.gateway.support.UpstreamStub.RecordedRequest;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

class HeaderHygieneIT extends GatewayIntegrationTest {

    private static final String SPOOFED_ADDRESS = "203.0.113.7";
    private static final String SPOOFED_HOST = "attacker.example";

    @Test
    void removesIdentityHeadersSentByTheClient() {
        HttpResponse<String> response = send(authorized("/api/v1/accounts")
                .header("X-User-Id", "someone-else")
                .header("X-User-Roles", "OPERATOR")
                .header("X-Forwarded-User", "someone-else")
                .header("X-Auth-Request-User", "someone-else"));

        assertThat(response.statusCode()).isEqualTo(200);
        RecordedRequest upstream = ACCOUNT_SERVICE.singleRequest();
        assertThat(upstream.header("X-User-Id")).isNull();
        assertThat(upstream.header("X-User-Roles")).isNull();
        assertThat(upstream.header("X-Forwarded-User")).isNull();
        assertThat(upstream.header("X-Auth-Request-User")).isNull();
        assertThat(upstream.header("Authorization")).startsWith("Bearer ");
    }

    @Test
    void replacesForwardingHeadersFromUntrustedClientsWithTheRealConnection() {
        HttpResponse<String> response = send(authorized("/api/v1/accounts")
                .header("X-Forwarded-For", SPOOFED_ADDRESS)
                .header("X-Forwarded-Host", SPOOFED_HOST)
                .header("X-Forwarded-Proto", "https")
                .header("Forwarded", "for=" + SPOOFED_ADDRESS + ";host=" + SPOOFED_HOST + ";proto=https"));

        assertThat(response.statusCode()).isEqualTo(200);
        RecordedRequest upstream = ACCOUNT_SERVICE.singleRequest();
        assertThat(upstream.header("X-Forwarded-For")).isEqualTo("127.0.0.1");
        assertThat(upstream.header("X-Forwarded-Host")).startsWith("localhost:");
        assertThat(upstream.header("X-Forwarded-Proto")).isEqualTo("http");
        assertThat(upstream.header("Forwarded")).contains("for=\"127.0.0.1:").contains("proto=http");
        assertThat(upstream.headers().values()).noneSatisfy(value -> assertThat(value)
                .containsAnyOf(SPOOFED_ADDRESS, SPOOFED_HOST, "https"));
    }
}
