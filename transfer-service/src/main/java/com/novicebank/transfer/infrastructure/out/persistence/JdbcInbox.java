package com.novicebank.transfer.infrastructure.out.persistence;

import com.novicebank.transfer.application.port.out.Inbox;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Repository
class JdbcInbox implements Inbox {

    private final JdbcClient jdbc;

    JdbcInbox(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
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
}
