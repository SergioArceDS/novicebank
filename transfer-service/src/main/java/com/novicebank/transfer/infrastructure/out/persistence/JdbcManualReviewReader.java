package com.novicebank.transfer.infrastructure.out.persistence;

import com.novicebank.transfer.application.port.in.ManualReviewPosition;
import com.novicebank.transfer.application.port.in.ManualReviewView;
import com.novicebank.transfer.application.port.out.ManualReviewReader;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
class JdbcManualReviewReader implements ManualReviewReader {

    private final JdbcClient jdbc;

    JdbcManualReviewReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ManualReviewView> findManualReviews(@Nullable ManualReviewPosition after, int limit) {
        StringBuilder sql = new StringBuilder("""
                SELECT id, amount, currency, destination_bank_code, destination_account_number_masked, created_at,
                       status_changed_at, network_queries, last_network_answer
                FROM transfer
                WHERE status = 'MANUAL_REVIEW'
                """);
        Map<String, Object> params = new HashMap<>();
        if (after != null) {
            sql.append(" AND (status_changed_at, id) > (:afterSince, :afterId)");
            params.put("afterSince", OffsetDateTime.ofInstant(after.manualReviewSince(), ZoneOffset.UTC));
            params.put("afterId", after.transferId());
        }
        sql.append(" ORDER BY status_changed_at, id LIMIT :limit");
        params.put("limit", limit);

        return jdbc.sql(sql.toString())
                .params(params)
                .query((resultSet, rowNumber) -> toView(resultSet))
                .list();
    }

    private static ManualReviewView toView(ResultSet resultSet) throws SQLException {
        return new ManualReviewView(
                resultSet.getObject("id", UUID.class),
                resultSet.getBigDecimal("amount").toPlainString(),
                resultSet.getString("currency"),
                resultSet.getString("destination_bank_code"),
                resultSet.getString("destination_account_number_masked"),
                resultSet.getObject("created_at", OffsetDateTime.class).toInstant(),
                resultSet.getObject("status_changed_at", OffsetDateTime.class).toInstant(),
                resultSet.getInt("network_queries"),
                resultSet.getString("last_network_answer"));
    }
}
