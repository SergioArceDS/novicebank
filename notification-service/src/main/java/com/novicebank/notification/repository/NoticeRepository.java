package com.novicebank.notification.repository;

import com.novicebank.notification.notice.Notice;
import com.novicebank.notification.notice.NoticeDraft;
import com.novicebank.notification.notice.NoticeType;
import com.novicebank.notification.notice.TransferEvent;
import com.novicebank.notification.notice.TransferFact;
import com.novicebank.notification.notice.TransferType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class NoticeRepository {

    private final JdbcClient jdbc;

    NoticeRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UUID> createPending(TransferEvent event, NoticeDraft draft, Instant now) {
        UUID id = UUID.randomUUID();
        TransferFact fact = event.fact();
        OffsetDateTime createdAt = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        int inserted = jdbc.sql("""
                        INSERT INTO notice (id, message_id, transfer_id, type, recipient_id, status, transfer_type,
                                            amount, currency, destination_account_masked, destination_bank_code,
                                            rejection_reason, occurred_at, attempts, next_attempt_at, created_at)
                        VALUES (:id, :messageId, :transferId, :type, :recipientId, 'PENDING', :transferType,
                                :amount, :currency, :destinationAccountMasked, :destinationBankCode,
                                :rejectionReason, :occurredAt, 0, :createdAt, :createdAt)
                        ON CONFLICT ON CONSTRAINT notice_transfer_recipient_type_uk DO NOTHING
                        """)
                .param("id", id)
                .param("messageId", event.messageId())
                .param("transferId", fact.transferId())
                .param("type", draft.type().name())
                .param("recipientId", draft.recipientId())
                .param("transferType", fact.type().name())
                .param("amount", fact.amount())
                .param("currency", fact.currency())
                .param("destinationAccountMasked", fact.destinationAccountMasked())
                .param("destinationBankCode", fact.destinationBankCode())
                .param("rejectionReason", event.rejectionReason())
                .param("occurredAt", OffsetDateTime.ofInstant(fact.occurredAt(), ZoneOffset.UTC))
                .param("createdAt", createdAt)
                .update();
        return inserted == 1 ? Optional.of(id) : Optional.empty();
    }

    public List<Notice> claimDue(Instant now, Instant leaseUntil, int limit) {
        return jdbc.sql("""
                        UPDATE notice SET next_attempt_at = :leaseUntil, attempts = attempts + 1
                        WHERE id IN (
                            SELECT id FROM notice
                            WHERE status = 'PENDING' AND next_attempt_at <= :now
                            ORDER BY next_attempt_at
                            LIMIT :limit
                            FOR UPDATE SKIP LOCKED)
                        RETURNING id, transfer_id, type, recipient_id, transfer_type, amount, currency,
                                  destination_account_masked, destination_bank_code, rejection_reason, occurred_at,
                                  attempts, created_at
                        """)
                .param("leaseUntil", utc(leaseUntil))
                .param("now", utc(now))
                .param("limit", limit)
                .query((resultSet, rowNumber) -> new Notice(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("transfer_id", UUID.class),
                        NoticeType.valueOf(resultSet.getString("type")),
                        resultSet.getString("recipient_id"),
                        TransferType.valueOf(resultSet.getString("transfer_type")),
                        resultSet.getBigDecimal("amount"),
                        resultSet.getString("currency"),
                        resultSet.getString("destination_account_masked"),
                        resultSet.getString("destination_bank_code"),
                        resultSet.getString("rejection_reason"),
                        resultSet.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                        resultSet.getInt("attempts"),
                        resultSet.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    public boolean markSent(UUID id, Instant now) {
        return finish(id, "SENT", now);
    }

    public boolean markSkipped(UUID id, Instant now) {
        return finish(id, "SKIPPED", now);
    }

    public boolean markFailed(UUID id, Instant now) {
        return finish(id, "FAILED", now);
    }

    public boolean reschedule(UUID id, Instant nextAttemptAt) {
        return jdbc.sql("UPDATE notice SET next_attempt_at = :nextAttemptAt WHERE id = :id AND status = 'PENDING'")
                .param("nextAttemptAt", utc(nextAttemptAt))
                .param("id", id)
                .update() == 1;
    }

    public int deleteFinishedBefore(Instant threshold) {
        return jdbc.sql("DELETE FROM notice WHERE status <> 'PENDING' AND finished_at < :threshold")
                .param("threshold", utc(threshold))
                .update();
    }

    private boolean finish(UUID id, String status, Instant now) {
        return jdbc.sql("""
                        UPDATE notice SET status = :status, finished_at = :now
                        WHERE id = :id AND status = 'PENDING'
                        """)
                .param("status", status)
                .param("now", utc(now))
                .param("id", id)
                .update() == 1;
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
