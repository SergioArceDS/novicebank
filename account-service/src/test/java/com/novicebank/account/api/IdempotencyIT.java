package com.novicebank.account.api;

import com.novicebank.account.api.support.ApiIntegrationTest;
import com.novicebank.account.application.port.in.PurgeExpiredIdempotencyRecordsUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencyIT extends ApiIntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PurgeExpiredIdempotencyRecordsUseCase purge;

    @Test
    void answersConflictWhileTheFirstRequestIsStillRunning() throws Exception {
        String alice = newCustomer();
        UUID key = UUID.randomUUID();

        try (Connection firstRequest = dataSource.getConnection()) {
            firstRequest.setAutoCommit(false);
            try (PreparedStatement claim = firstRequest.prepareStatement("""
                    INSERT INTO idempotency_record (owner_id, operation, idempotency_key, request_hash, created_at)
                    VALUES (?, 'OPEN_ACCOUNT', ?, ?, ?)
                    """)) {
                claim.setString(1, alice);
                claim.setObject(2, key);
                claim.setString(3, "0".repeat(64));
                claim.setTimestamp(4, Timestamp.from(Instant.now()));
                claim.executeUpdate();
            }

            assertThat(openAccount(alice, "USD", key))
                    .hasStatus(409)
                    .hasHeader("Retry-After", "1")
                    .bodyJson().extractingPath("$.code").isEqualTo("IDEMPOTENCY_REQUEST_IN_PROGRESS");

            firstRequest.rollback();
        }

        assertThat(openAccount(alice, "USD", key)).hasStatus(201).doesNotContainHeader(REPLAYED);
    }

    @Test
    void requiresTheIdempotencyKeyHeader() {
        assertThat(mvc.post().uri(ACCOUNTS)
                .with(customer(newCustomer()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currency\":\"USD\"}"))
                .hasStatus(400)
                .bodyJson().extractingPath("$.code").isEqualTo("IDEMPOTENCY_KEY_MISSING");
    }

    @Test
    void requiresTheIdempotencyKeyToBeAUuid() {
        assertThat(mvc.post().uri(ACCOUNTS)
                .with(customer(newCustomer()))
                .header(IDEMPOTENCY_KEY, "not-a-uuid")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currency\":\"USD\"}"))
                .hasStatus(400)
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
                    assertThat(json).extractingPath("$.errors[0].field").isEqualTo(IDEMPOTENCY_KEY);
                });
    }

    @Test
    void scopesKeysByCustomer() {
        UUID sharedKey = UUID.randomUUID();

        assertThat(openAccount(newCustomer(), "USD", sharedKey)).hasStatus(201);
        assertThat(openAccount(newCustomer(), "EUR", sharedKey)).hasStatus(201).doesNotContainHeader(REPLAYED);
    }

    @Test
    void purgesKeysOlderThanTheRetentionWindow() {
        String alice = newCustomer();
        UUID key = UUID.randomUUID();
        assertThat(openAccount(alice, "USD", key)).hasStatus(201);

        clock.advance(Duration.ofHours(25));
        int purged = purge.purgeOlderThan(Duration.ofHours(24));

        assertThat(purged).isPositive();
        assertThat(jdbc.sql("SELECT count(*) FROM idempotency_record WHERE owner_id = :owner")
                .param("owner", alice).query(Integer.class).single()).isZero();
        assertThat(openAccount(alice, "EUR", key)).hasStatus(201).doesNotContainHeader(REPLAYED);
    }
}
