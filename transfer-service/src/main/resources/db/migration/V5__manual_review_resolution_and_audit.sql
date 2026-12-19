ALTER TABLE transfer
    ADD COLUMN resolved_by         VARCHAR(255),
    ADD COLUMN resolution_decision VARCHAR(10),
    ADD COLUMN resolution_note     VARCHAR(500),
    ADD COLUMN resolved_at         TIMESTAMPTZ;

ALTER TABLE transfer
    ADD CONSTRAINT transfer_resolution_ck CHECK (
        (resolved_by IS NULL AND resolution_decision IS NULL AND resolution_note IS NULL AND resolved_at IS NULL)
        OR (resolved_by IS NOT NULL AND resolution_note IS NOT NULL AND resolved_at IS NOT NULL
            AND type = 'INTERBANK'
            AND ((resolution_decision = 'CONFIRM' AND status IN ('CAPTURING', 'COMPLETED'))
                 OR (resolution_decision = 'DISCARD' AND status IN ('RELEASING', 'REJECTED')))));

CREATE INDEX transfer_manual_review_idx ON transfer (status_changed_at, id) WHERE status = 'MANUAL_REVIEW';

CREATE TABLE manual_review_audit_event (
    id             UUID         PRIMARY KEY,
    transfer_id    UUID         NOT NULL,
    operator_id    VARCHAR(255) NOT NULL,
    decision       VARCHAR(10)  NOT NULL CHECK (decision IN ('CONFIRM', 'DISCARD')),
    network_answer VARCHAR(30),
    outcome        VARCHAR(30)  NOT NULL CHECK (outcome IN ('APPLIED', 'CONFLICTS_WITH_NETWORK',
                                                            'NOT_IN_MANUAL_REVIEW', 'TRANSFER_NOT_FOUND')),
    occurred_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT manual_review_audit_event_network_answer_ck CHECK (
        outcome IN ('NOT_IN_MANUAL_REVIEW', 'TRANSFER_NOT_FOUND') OR network_answer IS NOT NULL)
);

CREATE INDEX manual_review_audit_event_transfer_idx ON manual_review_audit_event (transfer_id, occurred_at);
