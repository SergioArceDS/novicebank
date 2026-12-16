package com.novicebank.account.api;

import com.novicebank.account.api.support.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ApiErrorsIT extends ApiIntegrationTest {

    @Test
    void answersUnauthenticatedRequestsWithAProblemAndABearerChallenge() {
        assertThat(mvc.get().uri(ACCOUNTS))
                .hasStatus(401)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .satisfies(result -> assertThat(result.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE))
                        .startsWith("Bearer"))
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.code").isEqualTo("UNAUTHENTICATED");
                    assertThat(json).extractingPath("$.type").isEqualTo("urn:novicebank:problem:unauthenticated");
                    assertThat(json).extractingPath("$.instance").isEqualTo(ACCOUNTS);
                });
    }

    @Test
    void forbidsTokensWithoutTheCustomerRole() {
        assertThat(mvc.get().uri(ACCOUNTS).with(tokenWithRoles(newCustomer(), "OPERATOR")))
                .hasStatus(403)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson().extractingPath("$.code").isEqualTo("FORBIDDEN");
    }

    @Test
    void describesValidationErrorsWithAStableContract() {
        assertThat(mvc.post().uri(ACCOUNTS)
                .with(customer(newCustomer()))
                .header(IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .hasStatus(400)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.type").isEqualTo("urn:novicebank:problem:validation-failed");
                    assertThat(json).extractingPath("$.title").isEqualTo("Validation failed");
                    assertThat(json).extractingPath("$.status").isEqualTo(400);
                    assertThat(json).extractingPath("$.instance").isEqualTo(ACCOUNTS);
                    assertThat(json).extractingPath("$.errors[0].field").isEqualTo("currency");
                });
    }

    @Test
    void rejectsUnreadableJson() {
        assertThat(mvc.post().uri(ACCOUNTS)
                .with(customer(newCustomer()))
                .header(IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currency\":"))
                .hasStatus(400)
                .bodyJson().extractingPath("$.code").isEqualTo("MALFORMED_REQUEST");
    }

    @Test
    void rejectsUnsupportedMethods() {
        assertThat(mvc.delete().uri(ACCOUNTS).with(customer(newCustomer())))
                .hasStatus(405)
                .bodyJson().extractingPath("$.code").isEqualTo("METHOD_NOT_ALLOWED");
    }

    @Test
    void answersUnknownRoutesWithNotFound() {
        assertThat(mvc.get().uri("/api/v1/unknown").with(customer(newCustomer())))
                .hasStatus(404)
                .bodyJson().extractingPath("$.code").isEqualTo("NOT_FOUND");
    }

    @Test
    void rejectsUnsupportedApiVersions() {
        assertThat(mvc.get().uri("/api/v2/accounts").with(customer(newCustomer())))
                .hasStatus(400)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void neverLeaksInternalDetails() {
        assertThat(mvc.post().uri(ACCOUNTS)
                .with(customer(newCustomer()))
                .header(IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currency\":"))
                .bodyText()
                .doesNotContain("Exception", "at com.", "at org.");
    }
}
