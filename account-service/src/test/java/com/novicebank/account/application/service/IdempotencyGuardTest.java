package com.novicebank.account.application.service;

import com.novicebank.account.application.exception.IdempotencyKeyReusedException;
import com.novicebank.account.application.port.in.IdempotencyKey;
import com.novicebank.account.application.port.in.IdempotentResult;
import com.novicebank.account.application.port.in.OpenAccountCommand;
import com.novicebank.account.application.port.out.IdempotencyClaim;
import com.novicebank.account.application.port.out.IdempotencyStore;
import com.novicebank.account.application.port.out.StoredIdempotentResult;
import com.novicebank.account.domain.account.OwnerId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotencyGuardTest {

    private final InMemoryIdempotencyStore store = new InMemoryIdempotencyStore();
    private final IdempotencyGuard guard = new IdempotencyGuard(store,
            Clock.fixed(Instant.parse("2026-12-14T15:30:00Z"), ZoneOffset.UTC));
    private final AtomicInteger executions = new AtomicInteger();
    private final IdempotencyKey key = new IdempotencyKey(UUID.randomUUID());

    @Test
    void executesTheActionForANewKey() {
        IdempotentResult<String> result = open("alice", "USD");

        assertThat(result).isEqualTo(IdempotentResult.executed("account-1"));
        assertThat(executions).hasValue(1);
    }

    @Test
    void replaysTheStoredResultForTheSameRequest() {
        open("alice", "USD");

        IdempotentResult<String> replay = open("alice", "USD");

        assertThat(replay).isEqualTo(IdempotentResult.replayed("account-1"));
        assertThat(executions).hasValue(1);
    }

    @Test
    void rejectsTheSameKeyWithADifferentRequest() {
        open("alice", "USD");

        assertThatThrownBy(() -> open("alice", "EUR")).isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(executions).hasValue(1);
    }

    @Test
    void scopesKeysByOwner() {
        open("alice", "USD");

        IdempotentResult<String> result = open("bob", "USD");

        assertThat(result.replayed()).isFalse();
        assertThat(executions).hasValue(2);
    }

    private IdempotentResult<String> open(String owner, String currency) {
        OpenAccountCommand command = new OpenAccountCommand(key, new OwnerId(owner), currency);
        return guard.execute(IdempotentOperation.OPEN_ACCOUNT, command, String.class,
                () -> "account-" + executions.incrementAndGet());
    }

    private static final class InMemoryIdempotencyStore implements IdempotencyStore {

        private final Map<List<Object>, StoredIdempotentResult<Object>> records = new HashMap<>();

        @Override
        public boolean tryClaim(IdempotencyClaim claim) {
            if (records.containsKey(idOf(claim))) {
                return false;
            }
            records.put(idOf(claim), new StoredIdempotentResult<>(claim.requestHash(), null));
            return true;
        }

        @Override
        public <T> StoredIdempotentResult<T> load(IdempotencyClaim claim, Class<T> resultType) {
            StoredIdempotentResult<Object> stored = records.get(idOf(claim));
            return new StoredIdempotentResult<>(stored.requestHash(), resultType.cast(stored.result()));
        }

        @Override
        public void complete(IdempotencyClaim claim, Object result) {
            records.put(idOf(claim), new StoredIdempotentResult<>(claim.requestHash(), result));
        }

        @Override
        public int deleteCreatedBefore(Instant threshold) {
            return 0;
        }

        private static List<Object> idOf(IdempotencyClaim claim) {
            return List.of(claim.owner(), claim.operation(), claim.key());
        }
    }
}
