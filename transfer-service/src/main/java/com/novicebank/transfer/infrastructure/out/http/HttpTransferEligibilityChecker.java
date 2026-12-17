package com.novicebank.transfer.infrastructure.out.http;

import com.novicebank.transfer.application.port.out.EligibilityRequest;
import com.novicebank.transfer.application.port.out.EligibilityResult;
import com.novicebank.transfer.application.port.out.TransferEligibilityChecker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.regex.Pattern;

@Component
class HttpTransferEligibilityChecker implements TransferEligibilityChecker {

    static final String PATH = "/api/v1/transfer-eligibility-checks";
    static final String UNAVAILABLE_METRIC = "transfers.eligibility.unavailable";

    private static final Logger log = LoggerFactory.getLogger(HttpTransferEligibilityChecker.class);
    private static final Pattern REASON = Pattern.compile("[A-Z][A-Z_]{0,59}");

    private final RestClient accountService;
    private final Counter unavailable;

    HttpTransferEligibilityChecker(RestClient accountServiceClient, MeterRegistry meterRegistry) {
        this.accountService = accountServiceClient;
        this.unavailable = Counter.builder(UNAVAILABLE_METRIC)
                .description("Eligibility checks that failed and let the transfer through as PENDING")
                .register(meterRegistry);
    }

    @Override
    public EligibilityResult check(EligibilityRequest request) {
        try {
            EligibilityCheckResponse response = accountService.post()
                    .uri(PATH)
                    .headers(headers -> {
                        String token = bearerToken();
                        if (token != null) {
                            headers.setBearerAuth(token);
                        }
                    })
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new EligibilityCheckBody(request.sourceAccountId().toString(),
                            request.destinationAccountNumber().value(), request.amount().toPlainString(),
                            request.currency()))
                    .retrieve()
                    .body(EligibilityCheckResponse.class);
            return interpret(response);
        } catch (RestClientResponseException e) {
            return unavailable("account-service answered " + e.getStatusCode().value());
        } catch (RestClientException e) {
            return unavailable(e.getClass().getSimpleName());
        }
    }

    private EligibilityResult interpret(@Nullable EligibilityCheckResponse response) {
        if (response == null) {
            return unavailable("an empty response");
        }
        if (response.eligible()) {
            return EligibilityResult.eligible();
        }
        String reason = response.reason();
        if (reason == null || !REASON.matcher(reason).matches()) {
            return unavailable("an unexpected rejection reason");
        }
        return EligibilityResult.rejected(reason);
    }

    private EligibilityResult unavailable(String cause) {
        unavailable.increment();
        log.warn("The eligibility check was not available ({}); accepting the transfer as PENDING", cause);
        return EligibilityResult.unavailable();
    }

    private static @Nullable String bearerToken() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication instanceof JwtAuthenticationToken jwt ? jwt.getToken().getTokenValue() : null;
    }
}
