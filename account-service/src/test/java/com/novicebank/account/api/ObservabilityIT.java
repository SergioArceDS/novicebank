package com.novicebank.account.api;

import com.novicebank.account.api.support.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class ObservabilityIT extends ApiIntegrationTest {

    private static final String TRACE_ID = "[0-9a-f]{32}";

    @Test
    void securityProblemsCarryTheTraceId() {
        assertThat(mvc.get().uri(ACCOUNTS))
                .hasStatus(401)
                .bodyJson().extractingPath("$.traceId").asString().matches(TRACE_ID);
    }

    @Test
    void validationProblemsCarryTheTraceId() {
        assertThat(mvc.post().uri(ACCOUNTS)
                .with(customer(newCustomer()))
                .header(IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .hasStatus(400)
                .bodyJson().extractingPath("$.traceId").asString().matches(TRACE_ID);
    }

    @Test
    void businessRuleProblemsCarryTheTraceId() {
        assertThat(openAccount(newCustomer(), "JPY", UUID.randomUUID()))
                .hasStatus(422)
                .bodyJson().extractingPath("$.traceId").asString().matches(TRACE_ID);
    }

    @Test
    void logsEachCommittedOperationOnceWithoutTheAccountNumber(CapturedOutput output) {
        String alice = newCustomer();
        UUID key = UUID.randomUUID();
        MvcTestResult opened = openAccount(alice, "USD", key);
        UUID accountId = UUID.fromString(body(opened).get("id").asString());
        String accountNumber = body(opened).get("number").asString();

        assertThat(openAccount(alice, "USD", key)).hasStatus(201).containsHeader(REPLAYED);
        deposit(alice, accountId, "250.00", "USD");

        String logs = output.getAll();
        assertThat(logs).containsOnlyOnce("Account " + accountId + " opened");
        assertThat(logs).containsPattern("Demo deposit [0-9a-f-]{36} posted to account " + accountId);
        assertThat(logs).doesNotContain(accountNumber);
    }
}
