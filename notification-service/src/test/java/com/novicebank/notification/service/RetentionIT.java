package com.novicebank.notification.service;

import com.novicebank.notification.support.NotificationIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RetentionIT extends NotificationIntegrationTest {

    @Autowired
    private RetentionService retention;

    @Test
    void rf10_13_purgesFinishedNoticesAfterThirtyDaysAndInboxEntriesAfterFourteen() {
        Instant now = clock.peek();
        UUID sentLongAgo = notice("SENT", now.minus(Duration.ofDays(31)));
        UUID failedLongAgo = notice("FAILED", now.minus(Duration.ofDays(31)));
        UUID skippedRecently = notice("SKIPPED", now.minus(Duration.ofDays(29)));
        UUID stillPending = notice("PENDING", null);
        UUID oldMessage = inboxEntry(now.minus(Duration.ofDays(15)));
        UUID recentMessage = inboxEntry(now.minus(Duration.ofDays(13)));

        RetentionService.Purged purged = retention.purge();

        assertThat(purged.finishedNotices()).isGreaterThanOrEqualTo(2);
        assertThat(purged.inboxMessages()).isGreaterThanOrEqualTo(1);
        assertThat(noticeExists(sentLongAgo)).isFalse();
        assertThat(noticeExists(failedLongAgo)).isFalse();
        assertThat(noticeExists(skippedRecently)).isTrue();
        assertThat(noticeExists(stillPending)).isTrue();
        assertThat(inInbox(oldMessage)).isFalse();
        assertThat(inInbox(recentMessage)).isTrue();
    }

    private UUID notice(String status, Instant finishedAt) {
        UUID id = UUID.randomUUID();
        OffsetDateTime longAgo = utc(clock.peek().minus(Duration.ofDays(40)));
        jdbc.sql("""
                        INSERT INTO notice (id, message_id, transfer_id, type, recipient_id, status, transfer_type,
                                            amount, currency, destination_account_masked, occurred_at, attempts,
                                            next_attempt_at, created_at, finished_at)
                        VALUES (:id, :messageId, :transferId, 'TRANSFER_SENT', :recipientId, :status, 'INTERNAL',
                                10.00, 'USD', '****6594', :createdAt, 1, :nextAttemptAt, :createdAt, :finishedAt)
                        """)
                .param("id", id)
                .param("messageId", UUID.randomUUID())
                .param("transferId", UUID.randomUUID())
                .param("recipientId", "customer-" + UUID.randomUUID())
                .param("status", status)
                .param("createdAt", longAgo)
                .param("nextAttemptAt", utc(clock.peek().plus(Duration.ofDays(1))))
                .param("finishedAt", finishedAt == null ? null : utc(finishedAt))
                .update();
        return id;
    }

    private UUID inboxEntry(Instant receivedAt) {
        UUID messageId = UUID.randomUUID();
        jdbc.sql("INSERT INTO inbox_message (message_id, type, received_at) VALUES (:id, 'TransferCompleted', :at)")
                .param("id", messageId)
                .param("at", utc(receivedAt))
                .update();
        return messageId;
    }

    private boolean noticeExists(UUID id) {
        return jdbc.sql("SELECT count(*) FROM notice WHERE id = :id").param("id", id).query(Long.class).single() == 1;
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
