package com.novicebank.transfer.api;

import com.novicebank.transfer.api.support.ApiIntegrationTest;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreaker.State;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class EligibilityCheckResilienceIT extends ApiIntegrationTest {

    private static final int MINIMUM_CALLS = 5;

    @Autowired
    private MeterRegistry meterRegistry;

    @ParameterizedTest
    @ValueSource(ints = {502, 503, 504})
    void retriesATransientFailureOnceAndUsesTheSecondAnswer(int status) {
        double before = unavailableChecks();
        accountService.respondRejected("INSUFFICIENT_FUNDS");
        accountService.failNextRequestWith(status);

        assertThat(transfer())
                .hasStatus(422)
                .bodyJson().extractingPath("$.code").isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(accountService.requests()).hasSize(2);
        assertThat(unavailableChecks()).isEqualTo(before);
    }

    @Test
    void retriesADroppedConnectionOnceAndUsesTheSecondAnswer() {
        accountService.respondRejected("SAME_ACCOUNT");
        accountService.dropNextConnection();

        assertThat(transfer()).hasStatus(422);
        assertThat(accountService.requests()).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404, 409, 500})
    void doesNotRetryAFailureThatARetryWouldRepeat(int status) {
        accountService.respondWithStatus(status);

        assertThat(transfer()).hasStatus(202).bodyJson().extractingPath("$.status").isEqualTo("PENDING");
        assertThat(accountService.requests()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 404})
    void keepsTheCircuitClosedWhenAccountServiceAnswersWithAClientError(int status) {
        accountService.respondWithStatus(status);

        for (int i = 0; i < MINIMUM_CALLS * 2; i++) {
            assertThat(transfer()).hasStatus(202);
        }

        assertThat(circuit().getState()).isEqualTo(State.CLOSED);
    }

    @Test
    void opensTheCircuitAndStopsCallingAccountService(CapturedOutput output) {
        accountService.respondWithStatus(500);
        for (int i = 0; i < MINIMUM_CALLS; i++) {
            assertThat(transfer()).hasStatus(202);
        }
        assertThat(circuit().getState()).isEqualTo(State.OPEN);
        accountService.reset();
        double before = unavailableChecks();

        MvcTestResult result = transfer();

        assertThat(result).hasStatus(202).bodyJson().extractingPath("$.status").isEqualTo("PENDING");
        assertThat(accountService.requests()).isEmpty();
        assertThat(unavailableChecks()).isEqualTo(before + 1);
        assertThat(output.getOut()).contains("the account-service circuit is open");
    }

    @Test
    void countsARetriedRequestOnceWhenItFinallyFails() {
        accountService.respondWithStatus(503);
        for (int i = 0; i < MINIMUM_CALLS; i++) {
            assertThat(transfer()).hasStatus(202);
        }

        assertThat(circuit().getState()).isEqualTo(State.OPEN);
        assertThat(accountService.requests()).hasSize(MINIMUM_CALLS * 2);
    }

    @Test
    void keepsTheCircuitClosedWhenTheRetryRescuesEveryRequest() {
        accountService.respondRejected("INSUFFICIENT_FUNDS");
        accountService.failEveryOtherRequestWith(503);

        for (int i = 0; i < MINIMUM_CALLS * 2; i++) {
            assertThat(transfer()).hasStatus(422);
        }

        assertThat(circuit().getState()).isEqualTo(State.CLOSED);
        assertThat(circuit().getMetrics().getNumberOfFailedCalls()).isZero();
        assertThat(accountService.requests()).hasSize(MINIMUM_CALLS * 4);
    }

    @Test
    void closesTheCircuitAfterTheTrialCallsSucceed() {
        circuit().transitionToOpenState();
        circuit().transitionToHalfOpenState();

        assertThat(transfer()).hasStatus(202);
        assertThat(transfer()).hasStatus(202);

        assertThat(circuit().getState()).isEqualTo(State.CLOSED);
        assertThat(accountService.requests()).hasSize(2);
    }

    @Test
    void exposesTheCircuitStateInActuatorAndAsAMetric() {
        circuit().transitionToOpenState();

        assertThat(mvc.get().uri("/actuator/circuitbreakers").exchange())
                .hasStatusOk()
                .bodyJson().extractingPath("$.circuitBreakers.accountService.state").isEqualTo("OPEN");
        assertThat(meterRegistry.get("resilience4j.circuitbreaker.state")
                .tag("name", ACCOUNT_SERVICE_CIRCUIT).tag("state", "open").gauge().value()).isEqualTo(1.0);
    }

    private MvcTestResult transfer() {
        return createTransfer(newCustomer(), transferBody(UUID.randomUUID(), DESTINATION, "10.00", null),
                UUID.randomUUID());
    }

    private CircuitBreaker circuit() {
        return circuitBreakers.circuitBreaker(ACCOUNT_SERVICE_CIRCUIT);
    }

    private double unavailableChecks() {
        return meterRegistry.counter("transfers.eligibility.unavailable").count();
    }
}
