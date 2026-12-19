package com.novicebank.transfer.infrastructure.out.persistence;

import com.novicebank.transfer.application.port.in.TransferPosition;
import com.novicebank.transfer.application.port.in.TransferView;
import com.novicebank.transfer.application.port.out.TransferReader;
import com.novicebank.transfer.domain.transfer.CustomerId;
import com.novicebank.transfer.domain.transfer.TransferId;
import com.novicebank.transfer.domain.transfer.TransferStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcTransferReader implements TransferReader {

    private static final String SELECT_TRANSFERS = """
            SELECT id, type, status, source_account_id, destination_bank_code, destination_account_number_masked,
                   amount, currency, description, rejection_reason, created_at, completed_at
            FROM transfer
            WHERE initiator_id = :initiator
            """;

    private final JdbcClient jdbc;

    JdbcTransferReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<TransferView> findByIdAndInitiator(TransferId id, CustomerId initiator) {
        return jdbc.sql(SELECT_TRANSFERS + " AND id = :id")
                .param("initiator", initiator.value())
                .param("id", id.value())
                .query((resultSet, rowNumber) -> toView(resultSet))
                .optional();
    }

    @Override
    public List<TransferView> findByInitiator(CustomerId initiator, @Nullable TransferStatus status,
                                              @Nullable TransferPosition after, int limit) {
        StringBuilder sql = new StringBuilder(SELECT_TRANSFERS);
        Map<String, Object> params = new HashMap<>();
        params.put("initiator", initiator.value());
        if (status != null) {
            sql.append(" AND status = :status");
            params.put("status", status.name());
        }
        if (after != null) {
            sql.append(" AND (created_at, id) < (:afterCreatedAt, :afterId)");
            params.put("afterCreatedAt", utc(after.createdAt()));
            params.put("afterId", after.id());
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT :limit");
        params.put("limit", limit);

        return jdbc.sql(sql.toString())
                .params(params)
                .query((resultSet, rowNumber) -> toView(resultSet))
                .list();
    }

    private static TransferView toView(ResultSet resultSet) throws SQLException {
        OffsetDateTime completedAt = resultSet.getObject("completed_at", OffsetDateTime.class);
        return new TransferView(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("type"),
                resultSet.getString("status"),
                resultSet.getObject("source_account_id", UUID.class),
                resultSet.getString("destination_bank_code"),
                resultSet.getString("destination_account_number_masked"),
                resultSet.getBigDecimal("amount").toPlainString(),
                resultSet.getString("currency"),
                resultSet.getString("description"),
                resultSet.getString("rejection_reason"),
                resultSet.getObject("created_at", OffsetDateTime.class).toInstant(),
                completedAt == null ? null : completedAt.toInstant());
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
