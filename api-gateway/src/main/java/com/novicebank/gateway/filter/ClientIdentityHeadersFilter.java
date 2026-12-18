package com.novicebank.gateway.filter;

import org.springframework.cloud.gateway.server.mvc.filter.HttpHeadersFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.function.ServerRequest;

import java.util.List;

@Component
class ClientIdentityHeadersFilter implements HttpHeadersFilter.RequestHttpHeadersFilter, Ordered {

    static final List<String> IDENTITY_HEADERS = List.of("X-User-Id", "X-User-Roles", "X-User-Email",
            "X-Forwarded-User", "X-Forwarded-Email", "X-Auth-Request-User", "X-Auth-Request-Email");

    @Override
    public HttpHeaders apply(HttpHeaders headers, ServerRequest request) {
        HttpHeaders filtered = HttpHeaders.copyOf(headers);
        IDENTITY_HEADERS.forEach(filtered::remove);
        return filtered;
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
