package com.novicebank.account.infrastructure.out.persistence;

import com.novicebank.account.application.port.in.StatementEntryView;
import com.novicebank.account.application.port.out.StatementReader;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.money.Money;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
class JdbcStatementReader implements StatementReader {

    private static final String SELECT_ENTRIES = """
            SELECT e.id, e.sequence, e.type, e.direction, e.amount, e.currency, e.balance_after,
                   t.description, e.counterparty_account_number, e.counterparty_bank_code, t.transfer_id,
                   e.posted_at
            FROM ledger_entry e
            JOIN ledger_transaction t ON t.id = e.transaction_id
            WHERE e.account_id = :accountId
            """;

    private final JdbcClient jdbc;

    JdbcStatementReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<StatementEntryView> read(AccountId accountId, @Nullable Long beforeSequence, @Nullable Instant from,
                                         @Nullable Instant to, int limit) {
        StringBuilder sql = new StringBuilder(SELECT_ENTRIES);
        Map<String, Object> params = new HashMap<>();
        params.put("accountId", accountId.value());
        if (beforeSequence != null) {
            sql.append(" AND e.sequence < :beforeSequence");
            params.put("beforeSequence", beforeSequence);
        }
        if (from != null) {
            sql.append(" AND e.posted_at >= :from");
            params.put("from", OffsetDateTime.ofInstant(from, ZoneOffset.UTC));
        }
        if (to != null) {
            sql.append(" AND e.posted_at <= :to");
            params.put("to", OffsetDateTime.ofInstant(to, ZoneOffset.UTC));
        }
        sql.append(" ORDER BY e.sequence DESC LIMIT :limit");
        params.put("limit", limit);

        return jdbc.sql(sql.toString())
                .params(params)
                .query((resultSet, rowNumber) -> toView(resultSet))
                .list();
    }

    private static StatementEntryView toView(ResultSet resultSet) throws SQLException {
        Currency currency = Currency.getInstance(resultSet.getString("currency"));
        String counterparty = resultSet.getString("counterparty_account_number");
        String counterpartyBank = resultSet.getString("counterparty_bank_code");
        return new StatementEntryView(
                resultSet.getObject("id", UUID.class),
                resultSet.getLong("sequence"),
                resultSet.getString("type"),
                resultSet.getString("direction"),
                format(resultSet.getBigDecimal("amount"), currency),
                currency.getCurrencyCode(),
                format(resultSet.getBigDecimal("balance_after"), currency),
                resultSet.getString("description"),
                maskedCounterparty(counterparty, counterpartyBank),
                counterpartyBank,
                resultSet.getObject("transfer_id", UUID.class),
                resultSet.getObject("posted_at", OffsetDateTime.class).toInstant());
    }

    private static @Nullable String maskedCounterparty(@Nullable String number, @Nullable String bankCode) {
        if (number == null) {
            return null;
        }
        return bankCode == null ? new AccountNumber(number).masked() : number;
    }

    private static String format(BigDecimal amount, Currency currency) {
        return new Money(amount, currency).toPlainString();
    }
}
