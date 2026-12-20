package com.novicebank.notification.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Repository
public class InboxRepository {

    private final JdbcClient jdbc;

    InboxRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean tryRecord(UUID messageId, String type, Instant receivedAt) {
        return jdbc.sql("""
                        INSERT INTO inbox_message (message_id, type, received_at)
                        VALUES (:messageId, :type, :receivedAt)
                        ON CONFLICT (message_id) DO NOTHING
                        """)
                .param("messageId", messageId)
                .param("type", type)
                .param("receivedAt", OffsetDateTime.ofInstant(receivedAt, ZoneOffset.UTC))
                .update() == 1;
    }

    public int deleteReceivedBefore(Instant threshold) {
        return jdbc.sql("DELETE FROM inbox_message WHERE received_at < :threshold")
                .param("threshold", OffsetDateTime.ofInstant(threshold, ZoneOffset.UTC))
                .update();
    }
}
