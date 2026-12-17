ALTER TABLE ledger_transaction DROP CONSTRAINT ledger_transaction_type_ck;
ALTER TABLE ledger_transaction ADD CONSTRAINT ledger_transaction_type_ck
    CHECK (type IN ('DEMO_DEPOSIT', 'INTERNAL_TRANSFER'));

ALTER TABLE ledger_entry DROP CONSTRAINT ledger_entry_type_ck;
ALTER TABLE ledger_entry ADD CONSTRAINT ledger_entry_type_ck
    CHECK (type IN ('DEMO_DEPOSIT', 'TRANSFER_OUT', 'TRANSFER_IN'));

CREATE TABLE inbox_message (
    message_id  UUID        PRIMARY KEY,
    type        VARCHAR(60) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX inbox_message_received_at_idx ON inbox_message (received_at);

CREATE TABLE outbox_message (
    id           UUID         PRIMARY KEY,
    topic        VARCHAR(120) NOT NULL,
    message_key  VARCHAR(120) NOT NULL,
    type         VARCHAR(60)  NOT NULL,
    payload      JSONB        NOT NULL,
    traceparent  VARCHAR(55),
    created_at   TIMESTAMPTZ  NOT NULL,
    published_at TIMESTAMPTZ
);

CREATE INDEX outbox_message_pending_idx ON outbox_message (created_at) WHERE published_at IS NULL;
CREATE INDEX outbox_message_published_at_idx ON outbox_message (published_at) WHERE published_at IS NOT NULL;
