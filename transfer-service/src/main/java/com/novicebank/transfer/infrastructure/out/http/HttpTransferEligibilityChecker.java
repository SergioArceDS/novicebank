package com.novicebank.transfer.infrastructure.out.http;

import com.novicebank.transfer.application.port.out.EligibilityRequest;
import com.novicebank.transfer.application.port.out.EligibilityResult;
import com.novicebank.transfer.application.port.out.TransferEligibilityChecker;
import com.novicebank.transfer.domain.transfer.AccountNumber;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.regex.Pattern;

@Component
class HttpTransferEligibilityChecker implements TransferEligibilityChecker {

    static final String UNAVAILABLE_METRIC = "transfers.eligibility.unavailable";

    private static final Logger log = LoggerFactory.getLogger(HttpTransferEligibilityChecker.class);
    private static final Pattern REASON = Pattern.compile("[A-Z][A-Z_]{0,59}");

    private final AccountServiceClient accountService;
    private final Counter unavailable;

    HttpTransferEligibilityChecker(AccountServiceClient accountService, MeterRegistry meterRegistry) {
        this.accountService = accountService;
        this.unavailable = Counter.builder(UNAVAILABLE_METRIC)
                .description("Eligibility checks that failed and let the transfer through as PENDING")
                .register(meterRegistry);
    }

    @Override
    public EligibilityResult check(EligibilityRequest request) {
        AccountNumber destination = request.destinationAccountNumber();
        EligibilityCheckBody body = new EligibilityCheckBody(request.sourceAccountId().toString(),
                destination == null ? null : destination.value(), request.amount().toPlainString(),
                request.currency());
        try {
            return interpret(accountService.checkEligibility(body));
        } catch (CallNotPermittedException e) {
            return unavailable("the account-service circuit is open");
        } catch (RestClientResponseException e) {
            return unavailable("account-service answered " + e.getStatusCode().value());
        } catch (RestClientException e) {
            return unavailable(e.getClass().getSimpleName());
        } catch (IllegalStateException e) {
            return unavailable("no registered instance of account-service");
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
}
