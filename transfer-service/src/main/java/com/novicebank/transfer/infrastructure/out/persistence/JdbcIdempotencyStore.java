package com.novicebank.transfer.infrastructure.out.persistence;

import com.novicebank.transfer.application.exception.IdempotencyRequestInProgressException;
import com.novicebank.transfer.application.port.out.IdempotencyClaim;
import com.novicebank.transfer.application.port.out.IdempotencyStore;
import com.novicebank.transfer.application.port.out.StoredIdempotentResult;
import com.novicebank.transfer.infrastructure.config.IdempotencyProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

@Repository
class JdbcIdempotencyStore implements IdempotencyStore {

    private static final String LOCK_NOT_AVAILABLE = "55P03";

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final String inProgressWait;

    JdbcIdempotencyStore(JdbcClient jdbc, JsonMapper jsonMapper, IdempotencyProperties properties) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.inProgressWait = properties.inProgressWait().toMillis() + "ms";
    }

    @Override
    public boolean tryClaim(IdempotencyClaim claim) {
        jdbc.sql("SELECT set_config('lock_timeout', :timeout, true)")
                .param("timeout", inProgressWait)
                .query()
                .singleValue();
        try {
            int inserted = jdbc.sql("""
                            INSERT INTO idempotency_record (owner_id, operation, idempotency_key, request_hash, created_at)
                            VALUES (:owner, :operation, :key, :requestHash, :createdAt)
                            ON CONFLICT (owner_id, operation, idempotency_key) DO NOTHING
                            """)
                    .param("owner", claim.owner().value())
                    .param("operation", claim.operation())
                    .param("key", claim.key().value())
                    .param("requestHash", claim.requestHash())
                    .param("createdAt", OffsetDateTime.ofInstant(claim.createdAt(), ZoneOffset.UTC))
                    .update();
            jdbc.sql("SET LOCAL lock_timeout TO DEFAULT").update();
            return inserted == 1;
        } catch (DataAccessException e) {
            if (isLockTimeout(e)) {
                throw new IdempotencyRequestInProgressException(e);
            }
            throw e;
        }
    }

    @Override
    public <T> Optional<StoredIdempotentResult<T>> find(IdempotencyClaim claim, Class<T> resultType) {
        return jdbc.sql("""
                        SELECT request_hash, result FROM idempotency_record
                        WHERE owner_id = :owner AND operation = :operation AND idempotency_key = :key
                          AND result IS NOT NULL
                        """)
                .param("owner", claim.owner().value())
                .param("operation", claim.operation())
                .param("key", claim.key().value())
                .query((resultSet, rowNumber) -> new StoredIdempotentResult<>(
                        resultSet.getString("request_hash"),
                        jsonMapper.readValue(resultSet.getString("result"), resultType)))
                .optional();
    }

    @Override
    public void complete(IdempotencyClaim claim, Object result) {
        jdbc.sql("""
                        UPDATE idempotency_record SET result = CAST(:result AS jsonb)
                        WHERE owner_id = :owner AND operation = :operation AND idempotency_key = :key
                        """)
                .param("result", jsonMapper.writeValueAsString(result))
                .param("owner", claim.owner().value())
                .param("operation", claim.operation())
                .param("key", claim.key().value())
                .update();
    }

    @Override
    public int deleteCreatedBefore(Instant threshold) {
        return jdbc.sql("DELETE FROM idempotency_record WHERE created_at < :threshold")
                .param("threshold", OffsetDateTime.ofInstant(threshold, ZoneOffset.UTC))
                .update();
    }

    private static boolean isLockTimeout(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sqlException && LOCK_NOT_AVAILABLE.equals(sqlException.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
