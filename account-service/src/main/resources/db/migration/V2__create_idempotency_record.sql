CREATE TABLE idempotency_record (
    owner_id        VARCHAR(255) NOT NULL,
    operation       VARCHAR(50)  NOT NULL,
    idempotency_key UUID         NOT NULL,
    request_hash    CHAR(64)     NOT NULL,
    result          JSONB,
    created_at      TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (owner_id, operation, idempotency_key)
);

CREATE INDEX idempotency_record_created_at_idx ON idempotency_record (created_at);
