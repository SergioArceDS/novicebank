package com.novicebank.gateway.route;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetryOnRefusedConnectionTest {

    private static final ResourceAccessException REFUSED =
            new ResourceAccessException("I/O error", new ConnectException("Connection refused"));
    private static final ResourceAccessException TIMED_OUT =
            new ResourceAccessException("I/O error", new SocketTimeoutException("Read timed out"));

    private final RetryOnRefusedConnection filter = new RetryOnRefusedConnection();

    @Test
    void retriesAGetOnceWhenTheConnectionIsRefused() throws Exception {
        ScriptedUpstream upstream = new ScriptedUpstream(REFUSED, null);

        ServerResponse response = filter.filter(request("GET"), upstream);

        assertThat(response.statusCode().value()).isEqualTo(200);
        assertThat(upstream.calls).isEqualTo(2);
    }

    @Test
    void givesUpAfterTheSecondRefusal() {
        ScriptedUpstream upstream = new ScriptedUpstream(REFUSED, REFUSED);

        assertThatThrownBy(() -> filter.filter(request("GET"), upstream)).isSameAs(REFUSED);
        assertThat(upstream.calls).isEqualTo(2);
    }

    @Test
    void neverRetriesAPost() {
        ScriptedUpstream upstream = new ScriptedUpstream(REFUSED, null);

        assertThatThrownBy(() -> filter.filter(request("POST"), upstream)).isSameAs(REFUSED);
        assertThat(upstream.calls).isEqualTo(1);
    }

    @Test
    void doesNotRetryATimeoutBecauseTheServiceMayHaveReceivedTheRequest() {
        ScriptedUpstream upstream = new ScriptedUpstream(TIMED_OUT, null);

        assertThatThrownBy(() -> filter.filter(request("GET"), upstream)).isSameAs(TIMED_OUT);
        assertThat(upstream.calls).isEqualTo(1);
    }

    private static ServerRequest request(String method) {
        return ServerRequest.create(new MockHttpServletRequest(method, "/api/v1/accounts"), List.of());
    }

    private static final class ScriptedUpstream implements HandlerFunction<ServerResponse> {

        private final Deque<ResourceAccessException> outcomes = new ArrayDeque<>();
        private int calls;

        ScriptedUpstream(ResourceAccessException first, ResourceAccessException second) {
            outcomes.add(first);
            if (second != null) {
                outcomes.add(second);
            }
        }

        @Override
        public ServerResponse handle(ServerRequest request) {
            calls++;
            ResourceAccessException failure = outcomes.poll();
            if (failure != null) {
                throw failure;
            }
            return ServerResponse.ok().build();
        }
    }
}
