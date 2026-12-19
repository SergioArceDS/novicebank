ALTER TABLE transfer
    ADD COLUMN next_network_attempt_at TIMESTAMPTZ,
    ADD COLUMN reconciliation_deadline TIMESTAMPTZ,
    ADD COLUMN network_queries         INTEGER     NOT NULL DEFAULT 0,
    ADD COLUMN last_network_query_at   TIMESTAMPTZ,
    ADD COLUMN last_network_answer     VARCHAR(30);

UPDATE transfer SET next_network_attempt_at = status_changed_at
WHERE status IN ('FUNDS_RESERVED', 'CONFIRMATION_UNKNOWN');

UPDATE transfer SET reconciliation_deadline = status_changed_at + INTERVAL '15 minutes'
WHERE status IN ('CONFIRMATION_UNKNOWN', 'MANUAL_REVIEW');

ALTER TABLE transfer
    ADD CONSTRAINT transfer_next_network_attempt_ck CHECK (
        (status IN ('FUNDS_RESERVED', 'CONFIRMATION_UNKNOWN')) = (next_network_attempt_at IS NOT NULL)),
    ADD CONSTRAINT transfer_reconciliation_deadline_ck CHECK (
        status NOT IN ('CONFIRMATION_UNKNOWN', 'MANUAL_REVIEW') OR reconciliation_deadline IS NOT NULL),
    ADD CONSTRAINT transfer_network_queries_ck CHECK (network_queries >= 0
                                                      AND (network_queries = 0) = (last_network_query_at IS NULL));

CREATE INDEX transfer_network_due_idx ON transfer (status, next_network_attempt_at)
    WHERE next_network_attempt_at IS NOT NULL;
