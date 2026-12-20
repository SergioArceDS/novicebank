package com.novicebank.account.api.support;

import com.novicebank.account.infrastructure.config.security.KeycloakRealmRoleConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@SpringBootTest(properties = {
        "novicebank.idempotency.in-progress-wait=2s",
        "management.tracing.export.otlp.enabled=false",
        "management.logging.export.otlp.enabled=false",
        "eureka.client.enabled=false"
})
@AutoConfigureMockMvc
@AutoConfigureTracing
@Import(TestInfrastructure.class)
public abstract class ApiIntegrationTest {

    protected static final String ACCOUNTS = "/api/v1/accounts";
    protected static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    protected static final String REPLAYED = "Idempotent-Replayed";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    protected MockMvcTester mvc;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected JdbcClient jdbc;

    protected static String newCustomer() {
        return "customer-" + UUID.randomUUID();
    }

    protected static RequestPostProcessor customer(String subject) {
        return tokenWithRoles(subject, "CUSTOMER");
    }

    protected static RequestPostProcessor tokenWithRoles(String subject, String... roles) {
        return jwt()
                .jwt(token -> token.subject(subject).claim("realm_access", Map.of("roles", List.of(roles))))
                .authorities(new KeycloakRealmRoleConverter());
    }

    protected MvcTestResult openAccount(String subject, String currency, UUID idempotencyKey) {
        return mvc.post().uri(ACCOUNTS)
                .with(customer(subject))
                .header(IDEMPOTENCY_KEY, idempotencyKey.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currency\":\"" + currency + "\"}")
                .exchange();
    }

    protected UUID openAccount(String subject, String currency) {
        MvcTestResult result = openAccount(subject, currency, UUID.randomUUID());
        assertThat(result).hasStatus(201);
        return UUID.fromString(body(result).get("id").asString());
    }

    protected MvcTestResult deposit(String subject, UUID accountId, String amount, String currency,
                                    UUID idempotencyKey) {
        return mvc.post().uri(ACCOUNTS + "/{id}/demo-deposits", accountId)
                .with(customer(subject))
                .header(IDEMPOTENCY_KEY, idempotencyKey.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":\"" + amount + "\",\"currency\":\"" + currency + "\"}")
                .exchange();
    }

    protected void deposit(String subject, UUID accountId, String amount, String currency) {
        assertThat(deposit(subject, accountId, amount, currency, UUID.randomUUID())).hasStatusOk();
    }

    protected JsonNode getAccount(String subject, UUID accountId) {
        MvcTestResult result = mvc.get().uri(ACCOUNTS + "/{id}", accountId).with(customer(subject)).exchange();
        assertThat(result).hasStatusOk();
        return body(result);
    }

    protected static JsonNode body(MvcTestResult result) {
        try {
            return JSON.readTree(result.getResponse().getContentAsString());
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    protected static <T> List<T> concurrently(int count, IntFunction<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(count)) {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int index = i;
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.apply(index);
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        }
    }
}
