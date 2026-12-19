package com.novicebank.transfer.infrastructure.out.persistence;

import com.novicebank.transfer.application.port.out.ResolutionAudit;
import com.novicebank.transfer.application.port.out.ResolutionAuditEvent;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Repository
class JdbcResolutionAudit implements ResolutionAudit {

    private final JdbcClient jdbc;

    JdbcResolutionAudit(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(ResolutionAuditEvent event) {
        jdbc.sql("""
                        INSERT INTO manual_review_audit_event
                            (id, transfer_id, operator_id, decision, network_answer, outcome, occurred_at)
                        VALUES (:id, :transferId, :operator, :decision, :networkAnswer, :outcome, :occurredAt)
                        """)
                .param("id", UUID.randomUUID())
                .param("transferId", event.transferId().value())
                .param("operator", event.operator().value())
                .param("decision", event.decision().name())
                .param("networkAnswer", event.networkAnswer())
                .param("outcome", event.outcome().name())
                .param("occurredAt", OffsetDateTime.ofInstant(event.occurredAt(), ZoneOffset.UTC))
                .update();
    }
}
