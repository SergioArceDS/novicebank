package com.novicebank.transfer.infrastructure.out.http;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class AccountServiceClient {

    static final String RESILIENCE_INSTANCE = "accountService";
    static final String ELIGIBILITY_CHECKS_PATH = "/api/v1/transfer-eligibility-checks";

    private final RestClient accountService;

    AccountServiceClient(RestClient accountServiceRestClient) {
        this.accountService = accountServiceRestClient;
    }

    @Retry(name = RESILIENCE_INSTANCE)
    @CircuitBreaker(name = RESILIENCE_INSTANCE)
    public @Nullable EligibilityCheckResponse checkEligibility(EligibilityCheckBody body) {
        return accountService.post()
                .uri(ELIGIBILITY_CHECKS_PATH)
                .headers(headers -> {
                    String token = bearerToken();
                    if (token != null) {
                        headers.setBearerAuth(token);
                    }
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(EligibilityCheckResponse.class);
    }

    private static @Nullable String bearerToken() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication instanceof JwtAuthenticationToken jwt ? jwt.getToken().getTokenValue() : null;
    }
}
